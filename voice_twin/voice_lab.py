"""Local own-voice enrollment and preview. No server, uploads or call injection."""
import argparse
import getpass
import hashlib
import io
import random
import tempfile
from pathlib import Path

from vault import MAX_PROFILE, open_profile, seal, write_new

LANGUAGES = {"en": "EN", "es": "ES", "fr": "FR", "zh": "ZH", "ja": "JP", "ko": "KR"}
PROMPTS = [
    "Hoy quiero practicar una conversación tranquila. Voy a explicar cómo fue mi día.",
    "La biblioteca está cerca de una plaza, donde se reúnen personas de distintas ciudades.",
    "Mañana podemos hablar de música, viajes y las cosas que aprendimos esta semana.",
    "Quiero que me escuches con claridad. Hablaré a un ritmo natural y sin prisas.",
    "Entre las montañas y el mar hay caminos que permiten descubrir nuevos lugares.",
    "Un buen proyecto necesita paciencia, curiosidad, preguntas y pruebas reproducibles.",
    "Cuando tenga dudas, pediré que repitan la información antes de tomar una decisión.",
    "Voy a describir una habitación luminosa, con una mesa, plantas y una ventana abierta.",
]

def model_digest(checkpoints: Path) -> str:
    digest = hashlib.sha256()
    for relative in ("converter/config.json", "converter/checkpoint.pth"):
        with (checkpoints / relative).open("rb") as stream:
            for chunk in iter(lambda: stream.read(1024 * 1024), b""):
                digest.update(chunk)
    return digest.hexdigest()

def converter(checkpoints: Path, device: str):
    from openvoice.api import ToneColorConverter
    engine = ToneColorConverter(str(checkpoints / "converter/config.json"), device=device)
    engine.load_ckpt(str(checkpoints / "converter/checkpoint.pth"))
    return engine

def record_own_voice(folder: Path) -> Path:
    import numpy as np
    import sounddevice as sd
    import soundfile as sf
    sample_rate = 16000
    chunks = []
    try:
        for prompt in random.SystemRandom().sample(PROMPTS, 4):
            print("\nLee la frase y sigue hablando de forma natural durante 12 segundos:")
            print(prompt)
            input("Pulsa Enter cuando estés listo y estés a solas: ")
            audio = sd.rec(sample_rate * 12, samplerate=sample_rate, channels=1, dtype="float32")
            sd.wait()
            audio = audio[:, 0]
            rms = float(np.sqrt(np.mean(audio**2)))
            clipping = float(np.mean(np.abs(audio) >= .98))
            voiced = float(np.mean(np.sqrt(np.mean(audio.reshape(-1, 320)**2, axis=1)) > .012))
            if rms < .008 or clipping > .01 or voiced < .12:
                raise ValueError("Muestra demasiado silenciosa, saturada o con poca actividad. Repite el alta.")
            chunks.append(audio)
        merged = np.concatenate(chunks)
        path = folder / "reference.wav"
        sf.write(path, merged, sample_rate, subtype="PCM_16")
        merged.fill(0)
        return path
    finally:
        for chunk in chunks:
            chunk.fill(0)

def enroll(args):
    import numpy as np
    from openvoice import se_extractor
    if args.profile.exists():
        raise ValueError("El perfil ya existe; no se sobrescribe.")
    print("Solo tu propia voz, en un espacio privado. No se admiten archivos de terceros.")
    if input("Confirma que es tu voz escribiendo MI VOZ: ").strip() != "MI VOZ":
        raise ValueError("Alta cancelada.")
    password = getpass.getpass("Frase de paso (12 caracteres mínimo): ")
    if len(password) < 12 or password != getpass.getpass("Repite la frase de paso: "):
        raise ValueError("Frase de paso inválida.")
    digest = model_digest(args.checkpoints)
    with tempfile.TemporaryDirectory(prefix="ci-voice-") as tmp:
        folder = Path(tmp)
        reference = record_own_voice(folder)
        engine = converter(args.checkpoints, args.device)
        embedding, _ = se_extractor.get_se(str(reference), engine, target_dir=str(folder / "processed"), vad=True)
        array = embedding.detach().cpu().numpy().astype("float32")
        if array.size > 16384 or not np.isfinite(array).all():
            raise ValueError("Embedding inválido.")
        buffer = io.BytesIO()
        np.save(buffer, array, allow_pickle=False)
        profile = seal(buffer.getvalue(), {
            "engine": "openvoice-v2", "model_sha256": digest, "own_voice_consent": True,
            "languages": list(LANGUAGES),
        }, password)
        write_new(args.profile, profile)
        array.fill(0)
    print("Perfil cifrado creado. No se conserva la referencia de voz de forma intencional.")

def preview(args):
    import numpy as np
    import torch
    import sounddevice as sd
    import soundfile as sf
    from melo.api import TTS
    if args.profile.stat().st_size > MAX_PROFILE:
        raise ValueError("Perfil demasiado grande.")
    password = getpass.getpass("Frase de paso del perfil: ")
    meta, data = open_profile(args.profile.read_bytes(), password)
    if meta["engine"] != "openvoice-v2" or meta["model_sha256"] != model_digest(args.checkpoints):
        raise ValueError("El perfil no corresponde al modelo instalado.")
    if args.language not in meta["languages"]:
        raise ValueError("Idioma no autorizado por el perfil.")
    print("Previsualización local: voz sintetizada con timbre parecido al tuyo, no autenticación ni suplantación.")
    text = input("Texto final que quieres sintetizar (máx. 400 caracteres): ").strip()
    if not text or len(text) > 400:
        raise ValueError("Texto vacío o demasiado largo.")
    print("Idioma:", args.language, "\nTexto:", text)
    if input("Escribe SINTESIS para aprobar exactamente ese texto: ").strip() != "SINTESIS":
        raise ValueError("Síntesis cancelada.")
    array = np.load(io.BytesIO(data), allow_pickle=False)
    if array.dtype != np.float32 or array.size > 16384 or not np.isfinite(array).all():
        raise ValueError("Embedding inválido.")
    target = torch.from_numpy(array).to(args.device)
    engine = converter(args.checkpoints, args.device)
    base = TTS(language=LANGUAGES[args.language], device=args.device)
    speakers = base.hps.data.spk2id
    selected = None
    for name in speakers:
        path = args.checkpoints / "base_speakers/ses" / (name.lower().replace("_", "-") + ".pth")
        if path.is_file():
            selected = (speakers[name], path)
            break
    if selected is None:
        raise ValueError("No hay embedding de voz base compatible.")
    source = torch.load(str(selected[1]), map_location=args.device, weights_only=True)
    with tempfile.TemporaryDirectory(prefix="ci-synthetic-") as tmp:
        folder = Path(tmp)
        raw, rendered = folder / "base.wav", folder / "synthetic.wav"
        base.tts_to_file(text, selected[0], str(raw), speed=1.0)
        # Keep the upstream watermark mechanism; never use for voice authentication.
        engine.convert(audio_src_path=str(raw), src_se=source, tgt_se=target,
                       output_path=str(rendered), message="@MyShell")
        audio, rate = sf.read(rendered, dtype="float32")
        try:
            print("Reproduciendo previsualización sintética local. Ctrl+C para detener.")
            sd.play(audio, rate)
            sd.wait()
        finally:
            sd.stop()
            audio.fill(0)
    array.fill(0)

def revoke(args):
    if input("Escribe REVOCAR para borrar el perfil local: ").strip() == "REVOCAR":
        args.profile.unlink()
        print("Perfil retirado. No recupera audio ya compartido ni garantiza borrado físico del almacenamiento.")

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--profile", required=True, type=Path)
    parser.add_argument("--checkpoints", type=Path, default=Path("checkpoints_v2"))
    parser.add_argument("--device", choices=["cpu", "cuda:0"], default="cpu")
    subs = parser.add_subparsers(dest="action", required=True)
    subs.add_parser("enroll").set_defaults(handler=enroll)
    p = subs.add_parser("preview")
    p.add_argument("--language", required=True, choices=LANGUAGES)
    p.set_defaults(handler=preview)
    subs.add_parser("revoke").set_defaults(handler=revoke)
    args = parser.parse_args()
    try:
        args.handler(args)
    except KeyboardInterrupt:
        print("\nOperación cancelada.")
        return 1
    except Exception:
        # Do not log reference paths, embeddings, text or provider exceptions.
        print("Operación no disponible: revisa consentimiento, modelos, perfil, permisos y dependencias.")
        return 1
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
