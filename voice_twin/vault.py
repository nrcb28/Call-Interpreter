"""Encrypted local profile envelope. Does not perform voice authentication."""
import base64
import hashlib
import json
import os
from pathlib import Path

from cryptography.hazmat.primitives.ciphers.aead import AESGCM

MAX_PROFILE = 512 * 1024
FORMAT = "call-interpreter-own-voice-v1"

def _b64(value: bytes) -> str:
    return base64.b64encode(value).decode("ascii")

def _decode(value: str) -> bytes:
    return base64.b64decode(value, validate=True)

def _aad(meta: dict) -> bytes:
    return json.dumps(meta, sort_keys=True, separators=(",", ":"), ensure_ascii=True).encode()

def _key(passphrase: str, salt: bytes) -> bytes:
    if len(passphrase) < 12:
        raise ValueError("Use a passphrase of at least 12 characters.")
    if len(salt) != 16:
        raise ValueError("Invalid salt.")
    return hashlib.scrypt(passphrase.encode("utf-8"), salt=salt, n=2**15, r=8, p=1,
                          dklen=32, maxmem=128*1024*1024)

def seal(embedding: bytes, metadata: dict, passphrase: str) -> bytes:
    if not embedding or len(embedding) > MAX_PROFILE // 2:
        raise ValueError("Invalid embedding size.")
    meta = {"format": FORMAT, **metadata}
    if meta["format"] != FORMAT or meta.get("own_voice_consent") is not True:
        raise ValueError("Own voice consent is required.")
    salt, nonce = os.urandom(16), os.urandom(12)
    encrypted = AESGCM(_key(passphrase, salt)).encrypt(nonce, embedding, _aad(meta))
    return json.dumps({"meta": meta, "salt": _b64(salt), "nonce": _b64(nonce),
                       "ciphertext": _b64(encrypted)}, separators=(",", ":")).encode()

def open_profile(blob: bytes, passphrase: str) -> tuple[dict, bytes]:
    if len(blob) > MAX_PROFILE:
        raise ValueError("Profile too large.")
    env = json.loads(blob)
    meta = env["meta"]
    if meta.get("format") != FORMAT or meta.get("own_voice_consent") is not True:
        raise ValueError("Invalid profile or revoked consent.")
    salt, nonce = _decode(env["salt"]), _decode(env["nonce"])
    if len(nonce) != 12:
        raise ValueError("Invalid nonce.")
    data = AESGCM(_key(passphrase, salt)).decrypt(nonce, _decode(env["ciphertext"]), _aad(meta))
    if not data or len(data) > MAX_PROFILE // 2:
        raise ValueError("Invalid embedding size.")
    return meta, data

def write_new(path: Path, blob: bytes) -> None:
    if len(blob) > MAX_PROFILE:
        raise ValueError("Profile too large.")
    # Exclusive creation; never overwrite another profile or follow an existing symlink.
    fd = os.open(path, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600)
    try:
        with os.fdopen(fd, "wb") as stream:
            stream.write(blob)
            stream.flush()
            os.fsync(stream.fileno())
    except Exception:
        path.unlink(missing_ok=True)
        raise
