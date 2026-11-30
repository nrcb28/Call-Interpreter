"""Inspect APK native libraries for ABI coverage and ELF PT_LOAD alignment.
ZIP alignment is independently checked by Android SDK zipalign in CI.
"""
import argparse
import json
import struct
import zipfile

PAGE = 16384
# (required page size, ELF class, e_machine)
ABI = {
    "armeabi-v7a": (4096, 1, 40),
    "arm64-v8a": (PAGE, 2, 183),
    "x86": (4096, 1, 3),
    "x86_64": (PAGE, 2, 62),
}

def elf_load_alignments(blob):
    if len(blob) < 52 or blob[:4] != b"\x7fELF" or blob[5] not in (1, 2):
        raise ValueError("Invalid ELF header")
    order = "<" if blob[5] == 1 else ">"
    if blob[4] == 2:
        if len(blob) < 64: raise ValueError("Truncated ELF64")
        offset = struct.unpack_from(order+"Q", blob, 32)[0]
        size, count = struct.unpack_from(order+"HH", blob, 54)
        alignment_offset, alignment_type, min_size = 48, "Q", 56
        file_offset, virtual_offset, file_size_offset, memory_size_offset = 8, 16, 32, 40
    elif blob[4] == 1:
        offset = struct.unpack_from(order+"I", blob, 28)[0]
        size, count = struct.unpack_from(order+"HH", blob, 42)
        alignment_offset, alignment_type, min_size = 28, "I", 32
        file_offset, virtual_offset, file_size_offset, memory_size_offset = 4, 8, 16, 20
    else:
        raise ValueError("Unknown ELF class")
    if size < min_size or count > 4096 or offset + size*count > len(blob):
        raise ValueError("Invalid program header table")
    alignments = []
    for index in range(count):
        start = offset + size*index
        if struct.unpack_from(order+"I", blob, start)[0] == 1:
            alignment=struct.unpack_from(order+alignment_type, blob, start+alignment_offset)[0]
            offset_in_file=struct.unpack_from(order+alignment_type,blob,start+file_offset)[0]
            virtual=struct.unpack_from(order+alignment_type,blob,start+virtual_offset)[0]
            file_size=struct.unpack_from(order+alignment_type,blob,start+file_size_offset)[0]
            memory_size=struct.unpack_from(order+alignment_type,blob,start+memory_size_offset)[0]
            if file_size>memory_size or offset_in_file+file_size>len(blob):raise ValueError("Invalid PT_LOAD bounds")
            if alignment > 1 and (offset_in_file - virtual) % alignment:
                raise ValueError("PT_LOAD offset/address not congruent at its declared alignment")
            alignments.append(alignment)
    if not alignments: raise ValueError("No PT_LOAD headers")
    return alignments

def inspect(apk, required_abis=()):
    results = []
    abi_libraries = {}
    with zipfile.ZipFile(apk) as archive:
        for entry in archive.infolist():
            parts = entry.filename.split("/")
            if len(parts) != 3 or parts[0] != "lib" or not parts[2].endswith(".so"):
                continue
            _, abi, library = parts
            abi_libraries.setdefault(abi, set()).add(library)
            page, elf_class, machine = ABI.get(abi, (None, None, None))
            record = {"library": entry.filename, "abi": abi, "required_elf_alignment": page}
            try:
                if page is None:
                    raise ValueError("Unsupported ABI")
                if entry.file_size > 256 * 1024 * 1024:
                    raise ValueError("Library exceeds inspection limit")
                blob = archive.read(entry)
                alignments = elf_load_alignments(blob)
                order = "<" if blob[5] == 1 else ">"
                if blob[4] != elf_class or struct.unpack_from(order + "H", blob, 18)[0] != machine:
                    raise ValueError("ELF architecture does not match its APK directory")
                record.update(
                    load_alignments=alignments,
                    elf_16k=all(a >= PAGE and a & (a - 1) == 0 for a in alignments),
                    elf_compatible=all(a >= page and a & (a - 1) == 0 for a in alignments),
                )
            except (ValueError, struct.error) as error:
                record.update(elf_16k=False, elf_compatible=False, error=str(error))
            results.append(record)
    # The public APK must carry the same native functionality on each advertised ABI.
    expected = set().union(*(abi_libraries.get(abi, set()) for abi in required_abis))
    missing_abis = sorted(set(required_abis) - abi_libraries.keys())
    missing_libraries = {
        abi: sorted(expected - abi_libraries[abi])
        for abi in required_abis if abi in abi_libraries and expected - abi_libraries[abi]
    }
    return {
        "libraries": results,
        "missing_abis": missing_abis,
        "missing_libraries": missing_libraries,
        "compatible_elf": (not missing_abis and not missing_libraries
                           and all(x["elf_compatible"] for x in results)),
    }


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("apk")
    p.add_argument("--strict", action="store_true")
    p.add_argument("--require-abis", nargs="+", choices=tuple(ABI), default=())
    args = p.parse_args()
    result = inspect(args.apk, args.require_abis)
    print(json.dumps(result, indent=2))
    if (args.strict or args.require_abis) and not result["compatible_elf"]:
        raise SystemExit(1)
