import struct
import pytest
from check_apk_native import elf_load_alignments

def fixture(alignment):
    blob=bytearray(120)
    blob[:6]=b"\x7fELF\x02\x01"
    struct.pack_into("<Q",blob,32,64)
    struct.pack_into("<HH",blob,54,56,1)
    struct.pack_into("<I",blob,64,1)
    struct.pack_into("<Q",blob,112,alignment)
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
