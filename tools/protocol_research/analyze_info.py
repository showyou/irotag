#!/usr/bin/env python3
"""Offline research only: no NFC, no APDU generation, no network."""
import argparse
import json
import re
from pathlib import Path

DITHR_SHA = "c534b661c5ad5aa997c86f189713fd705deb4d52"
COLOR_NAMES = {0: "black", 1: "white", 2: "red", 3: "yellow", 5: "green", 7: "blue"}

def parse_tlv(payload):
    result = {}
    i = 0
    while i < len(payload):
        if i + 2 > len(payload):
            raise ValueError("truncated TLV header")
        tag, length = payload[i:i + 2]
        end = i + 2 + length
        if end > len(payload):
            raise ValueError("truncated TLV value")
        if tag in result:
            raise ValueError("duplicate TLV tag")
        result[tag] = payload[i + 2:end]
        i = end
    return result

def candidate_config(response):
    if len(response) < 2 or response[-2:] != bytes.fromhex("9000"):
        raise ValueError("expected observed 9000 status; not a generic APDU decoder")
    tags = parse_tlv(response[:-2])
    a0, e0 = tags.get(0xA0, b""), tags.get(0xE0, b"")
    if len(a0) != 7 or len(e0) < 2:
        raise ValueError("missing or malformed A0/E0")
    size, count = e0[0] >> 4, e0[0] & 15
    if not 1 <= size <= 8 or len(e0) != 2 + 2 * count:
        raise ValueError("invalid extended-color length or size")
    channels = []
    for i in range(count):
        color_id, value = e0[2 + i*2:4 + i*2]
        if color_id not in COLOR_NAMES or any(c["id"] == color_id for c in channels):
            raise ValueError("unknown or duplicate color ID in this research profile")
        if not value & 0x80 or value & 0x7f >= 1 << size:
            raise ValueError("unsupported packed-index channel")
        channels.append({"id": color_id, "name": COLOR_NAMES[color_id], "raw_value": value, "index": value & 0x7f})
    width, height = int.from_bytes(a0[5:7], "big"), int.from_bytes(a0[3:5], "big")
    if width <= 0 or height <= 0 or width % 8:
        raise ValueError("unsupported dimensions: candidate needs width multiple of 8")
    if a0[2] >> 4 != count:
        raise ValueError("A0/E0 color count mismatch")
    plane_bytes = width * height // 8
    block_sizes = [min(2000, plane_bytes - i) for i in range(0, plane_bytes, 2000)]
    return {
        "evidence_level": "DITHR-code-compatible hypothesis, NOT display-verified",
        "source": "redphx/dithr@" + DITHR_SHA,
        "width_candidate": width, "height_candidate": height,
        "color_count_candidate": count, "packed_bits_per_pixel_candidate": size,
        "e0_second_byte_uninterpreted": e0[1],
        "channels_candidate": channels,
        "buffer_count_candidate": size, "bytes_per_buffer_candidate": plane_bytes,
        "total_bytes_candidate": plane_bytes * size,
        "lzo_input_block_sizes_per_buffer_candidate": block_sizes,
        "scan_candidate": "bottom-right to top-left before MSB-first packing",
        "warning": "Buffers are sequential stream slices, NOT independent bit/color planes. P1 semantics, orientation and refresh untested.",
        "tlvs": {f"{tag:02X}": {"length": len(value), "value": "REDACTED: device identifier candidate" if tag == 0xC1 else value.hex(" ").upper()} for tag, value in tags.items()},
        "response_bytes": len(response), "payload_bytes": len(response)-2, "sw_observed": "9000",
    }

def encode_candidate(color_ids, config):
    """Synthetic/offline only. Mirrors the packed branch, NOT a validated uploader."""
    width, height = config["width_candidate"], config["height_candidate"]
    bits = config["packed_bits_per_pixel_candidate"]
    channels = {c["id"]: c["index"] for c in config["channels_candidate"]}
    if len(color_ids) != width * height:
        raise ValueError("pixel count mismatch")
    packed = bytearray()
    accum = used = 0
    for color_id in reversed(color_ids):
        if color_id not in channels:
            raise ValueError("unsupported color")
        code = channels[color_id]
        for shift in range(bits - 1, -1, -1):
            accum = (accum << 1) | ((code >> shift) & 1)
            used += 1
            if used == 8:
                packed.append(accum)
                accum = used = 0
    if used:
        raise ValueError("incomplete byte")
    n = config["bytes_per_buffer_candidate"]
    buffers = [bytes(packed[i:i+n]) for i in range(0, len(packed), n)]
    if len(buffers) != config["buffer_count_candidate"] or any(len(b) != n for b in buffers):
        raise ValueError("buffer size mismatch")
    return buffers

def read_log(path):
    text = Path(path).read_text(encoding="utf-8")
    matches = re.findall(r"RX: ([0-9A-Fa-f ]+)(?=\n|$)", text)
    if len(matches) != 1:
        raise ValueError("this research tool expects exactly one RX record")
    return bytes.fromhex(matches[0])

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("log")
    parser.add_argument("--output", required=True)
    args = parser.parse_args()
    report = candidate_config(read_log(args.log))
    Path(args.output).write_text(json.dumps(report, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print("Redacted report written; raw C1 is not exported.")

if __name__ == "__main__":
    main()
