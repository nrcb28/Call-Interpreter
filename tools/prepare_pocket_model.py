"""Create a bounded Android model ZIP from an independently verified official tar.bz2."""
import argparse
import hashlib
import pathlib
import tarfile
import zipfile

NAMES={"lm_flow.int8.onnx","lm_main.int8.onnx","encoder.onnx","decoder.int8.onnx",
       "text_conditioner.onnx","vocab.json","token_scores.json"}
LIMIT=400*1024*1024

def digest(path):
    d=hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda:stream.read(1024*1024),b""):d.update(chunk)
    return d.hexdigest()

def prepare(archive, expected, output):
    if archive.stat().st_size>LIMIT or digest(archive).lower()!=expected.lower():
        raise ValueError("Archive SHA-256 mismatch or size limit")
    if output.exists():raise FileExistsError(output)
    seen=set();total=0
    try:
        with tarfile.open(archive,"r:bz2") as source,zipfile.ZipFile(output,"x",compression=zipfile.ZIP_DEFLATED) as target:
            for member in source:
                name=pathlib.PurePosixPath(member.name).name
                if name not in NAMES:continue
                if name in seen or not member.isfile() or not 0<member.size<=LIMIT:raise ValueError("Invalid member")
                total+=member.size
                if total>LIMIT:raise ValueError("Expanded size limit")
                seen.add(name)
                with source.extractfile(member) as stream,target.open(name,"w") as out:
                    remaining=member.size
                    while remaining:
                        chunk=stream.read(min(remaining,1024*1024))
                        if not chunk:raise ValueError("Truncated member")
                        out.write(chunk);remaining-=len(chunk)
            if seen!=NAMES:raise ValueError("Missing model files")
    except Exception:
        output.unlink(missing_ok=True);raise
    print("ZIP SHA-256:",digest(output))

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("archive",type=pathlib.Path);p.add_argument("sha256");p.add_argument("output",type=pathlib.Path)
    args=p.parse_args();prepare(args.archive,args.sha256,args.output)
