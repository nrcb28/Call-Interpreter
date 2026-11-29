import struct
import pytest
from zipfile import ZipFile

from check_apk_native import ABI, elf_load_alignments, inspect

def fixture(alignment, abi="arm64-v8a"):
    _, elf_class, machine = ABI[abi]
    blob = bytearray(120)
    blob[:6] = b"\x7fELF" + bytes([elf_class, 1])
    struct.pack_into("<H", blob, 18, machine)
    if elf_class == 2:
        struct.pack_into("<Q", blob, 32, 64)
        struct.pack_into("<HH", blob, 54, 56, 1)
        struct.pack_into("<I", blob, 64, 1)
        struct.pack_into("<Q", blob, 112, alignment)
    else:
        struct.pack_into("<I", blob, 28, 52)
        struct.pack_into("<HH", blob, 42, 32, 1)
        struct.pack_into("<I", blob, 52, 1)
        struct.pack_into("<I", blob, 80, alignment)
    return bytes(blob)

def test_elf64_alignment():
    assert elf_load_alignments(fixture(16384))==[16384]
    assert elf_load_alignments(fixture(4096))==[4096]
def test_malformed():
    with pytest.raises(ValueError):elf_load_alignments(b"bad")
    with pytest.raises(ValueError):elf_load_alignments(fixture(16384)[:-2])

def test_incongruent_and_invalid_bounds():
    blob=bytearray(fixture(16384))
    struct.pack_into("<Q",blob,80,4096)
    with pytest.raises(ValueError):elf_load_alignments(blob)
    blob=bytearray(fixture(16384))
    struct.pack_into("<Q",blob,96,121)
    struct.pack_into("<Q",blob,104,121)
    with pytest.raises(ValueError):elf_load_alignments(blob)


def test_full_abi_coverage_and_alignment(tmp_path):
    abis = ("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
    apk = tmp_path / "full.apk"
    for omit_library, lower_arm64_alignment in ((False, False), (True, False), (False, True)):
        with ZipFile(apk, "w") as archive:
            for abi in abis:
                alignment = 16384 if abi in ("arm64-v8a", "x86_64") else 4096
                if lower_arm64_alignment and abi == "arm64-v8a":
                    alignment = 4096
                if not (omit_library and abi == "x86"):
                    archive.writestr(f"lib/{abi}/libone.so", fixture(alignment, abi))
                archive.writestr(f"lib/{abi}/libtwo.so", fixture(alignment, abi))
        result = inspect(apk, abis)
        assert result["compatible_elf"] == (not omit_library and not lower_arm64_alignment)
        assert result["missing_abis"] == []
        assert result["missing_libraries"] == ({"x86": ["libone.so"]} if omit_library else {})


def test_full_missing_abi(tmp_path):
    apk = tmp_path / "arm-only.apk"
    with ZipFile(apk, "w") as archive:
        archive.writestr("lib/arm64-v8a/libone.so", fixture(16384))
    result = inspect(apk, ("arm64-v8a", "armeabi-v7a"))
    assert not result["compatible_elf"]
    assert result["missing_abis"] == ["armeabi-v7a"]


def test_elf_in_wrong_abi_directory_is_rejected(tmp_path):
    apk = tmp_path / "wrong-abi.apk"
    with ZipFile(apk, "w") as archive:
        archive.writestr("lib/armeabi-v7a/libone.so", fixture(16384, "x86"))
    result = inspect(apk, ("armeabi-v7a",))
    assert not result["compatible_elf"]
    assert "architecture" in result["libraries"][0]["error"]
