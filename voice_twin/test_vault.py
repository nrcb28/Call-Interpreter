import json
import pytest
from vault import seal, open_profile, write_new

PASSWORD = "a local passphrase for testing"
META = {"own_voice_consent": True, "engine": "test", "languages": ["en", "es"]}

def test_roundtrip():
    blob = seal(b"synthetic embedding fixture", META, PASSWORD)
    assert b"synthetic embedding fixture" not in blob
    meta, data = open_profile(blob, PASSWORD)
    assert meta["engine"] == "test"
    assert data == b"synthetic embedding fixture"

def test_wrong_password_and_tamper():
    blob = seal(b"fixture", META, PASSWORD)
    with pytest.raises(Exception):
        open_profile(blob, "another wrong password")
    env = json.loads(blob)
    env["meta"]["languages"] = ["ja"]
    with pytest.raises(Exception):
        open_profile(json.dumps(env).encode(), PASSWORD)

def test_consent_required():
    with pytest.raises(ValueError):
        seal(b"fixture", {"own_voice_consent": False}, PASSWORD)

def test_no_overwrite(tmp_path):
    path = tmp_path / "profile"
    write_new(path, b"one")
    with pytest.raises(FileExistsError):
        write_new(path, b"two")
    assert path.read_bytes() == b"one"
