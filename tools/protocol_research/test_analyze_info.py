"""Offline tests. SAMPLE is the real RX structure with C1 replaced by zeros."""
import copy
import json
import unittest
from analyze_info import candidate_config, parse_tlv, encode_candidate

SAMPLE = bytes.fromhex("A0 07 F0 07 60 00 F0 00 F0 A1 07 01 FF FF FF FF FF FF B1 01 21 B2 01 14 B3 01 00 C0 04 20 1E A0 01 C1 04 00 00 00 00 D1 07 01 20 00 00 00 00 00 E0 0E 46 E0 00 80 01 81 02 83 03 82 05 86 07 85 90 00")

def branch_reference(pixels, cfg):
    # Independent literal loop-order transcription of DITHR packed branch.
    width, height = cfg["width_candidate"], cfg["height_candidate"]
    count, bit_count = width * height, cfg["buffer_count_candidate"]
    values = {c["id"]: c["raw_value"] for c in cfg["channels_candidate"]}
    planes = [bytearray(count) for _ in range(bit_count)]
    plane = offset = 0
    for row in range(height-1, -1, -1):
        for col in range(width-1, -1, -1):
            channel = values[pixels[row * width + col]]
            assert channel & 0x80
            for j in range(bit_count):
                planes[plane][offset] = ((channel & 0x7f) >> (bit_count-j-1)) & 1
                offset += 1
                if offset == count:
                    offset = 0
                    plane += 1
    result = []
    for bits in planes:
        result.append(bytes(sum(bits[i+j] << (7-j) for j in range(8)) for i in range(0, len(bits), 8)))
    return result

class ProtocolResearchTests(unittest.TestCase):
    def setUp(self):
        self.cfg = candidate_config(SAMPLE)

    def test_real_structure(self):
        self.assertEqual(66, len(SAMPLE))
        self.assertEqual(64, self.cfg["payload_bytes"])
        self.assertEqual(9, len(self.cfg["tlvs"]))
        self.assertEqual("9000", self.cfg["sw_observed"])

    def test_dimensions_and_colors_candidate(self):
        self.assertEqual((240, 240, 6, 4), tuple(self.cfg[k] for k in ["width_candidate", "height_candidate", "color_count_candidate", "packed_bits_per_pixel_candidate"]))

    def test_packed_buffers_candidate(self):
        self.assertEqual(4, self.cfg["buffer_count_candidate"])
        self.assertEqual(7200, self.cfg["bytes_per_buffer_candidate"])
        self.assertEqual(28800, self.cfg["total_bytes_candidate"])
        self.assertEqual([2000, 2000, 2000, 1200], self.cfg["lzo_input_block_sizes_per_buffer_candidate"])

    def test_six_codes(self):
        self.assertEqual([0, 1, 3, 2, 6, 5], [c["index"] for c in self.cfg["channels_candidate"]])

    def test_c1_redacted(self):
        self.assertEqual({"length": 4, "value": "REDACTED: device identifier candidate"}, self.cfg["tlvs"]["C1"])

    def test_a1_uninterpreted(self):
        self.assertEqual("01 FF FF FF FF FF FF", self.cfg["tlvs"]["A1"]["value"])
        self.assertEqual(0xe0, self.cfg["e0_second_byte_uninterpreted"])

    def test_truncated_header(self):
        with self.assertRaises(ValueError): parse_tlv(bytes.fromhex("A0"))

    def test_truncated_value(self):
        with self.assertRaises(ValueError): parse_tlv(bytes.fromhex("A0 07 00"))

    def test_duplicate_tag(self):
        with self.assertRaises(ValueError): parse_tlv(bytes.fromhex("A0 00 A0 00"))

    def test_bad_status(self):
        with self.assertRaises(ValueError): candidate_config(SAMPLE[:-2] + bytes.fromhex("6A82"))

    def test_missing_e0(self):
        with self.assertRaises(ValueError): candidate_config(SAMPLE[:48] + bytes.fromhex("9000"))

    def test_invalid_e0_count(self):
        changed = SAMPLE.replace(bytes.fromhex("E0 0E 46"), bytes.fromhex("E0 0E 45"))
        with self.assertRaises(ValueError): candidate_config(changed)

    def test_color_count_mismatch(self):
        changed = SAMPLE.replace(bytes.fromhex("F0 07 60"), bytes.fromhex("F0 07 40"))
        with self.assertRaises(ValueError): candidate_config(changed)

    def test_unknown_color_id(self):
        changed = SAMPLE.replace(bytes.fromhex("07 85"), bytes.fromhex("09 85"))
        with self.assertRaises(ValueError): candidate_config(changed)

    def test_non_packed_value(self):
        changed = SAMPLE.replace(bytes.fromhex("00 80 01 81"), bytes.fromhex("00 00 01 81"))
        with self.assertRaises(ValueError): candidate_config(changed)

    def test_uniform_colors_synthetic_only(self):
        for color, byte in [(0, 0x00), (1, 0x11), (2, 0x33), (3, 0x22), (5, 0x66), (7, 0x55)]:
            with self.subTest(color=color):
                buffers = encode_candidate([color] * (240*240), self.cfg)
                self.assertEqual([bytes([byte])*7200]*4, buffers)

    def test_mixed_scan_reference_synthetic_only(self):
        cfg = copy.deepcopy(self.cfg)
        cfg.update(width_candidate=8, height_candidate=2, bytes_per_buffer_candidate=2)
        pixels = [0, 1, 2, 3, 5, 7, 0, 1, 2, 3, 5, 7, 0, 1, 2, 3]
        actual = encode_candidate(pixels, cfg)
        self.assertEqual(branch_reference(pixels, cfg), actual)
        self.assertEqual(bytes.fromhex("23"), actual[0][:1])

    def test_wrong_pixel_count(self):
        with self.assertRaises(ValueError): encode_candidate([0], self.cfg)

    def test_unknown_input_color(self):
        with self.assertRaises(ValueError): encode_candidate([99] * (240*240), self.cfg)

if __name__ == "__main__":
    unittest.main()
