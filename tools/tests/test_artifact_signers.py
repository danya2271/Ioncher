import unittest
from tools.verify_artifacts import signer_digests


class SignerOutputTest(unittest.TestCase):
    def test_ordinary_signer(self):
        digest = "a" * 64
        self.assertEqual(signer_digests(f"Signer #1 certificate SHA-256 digest: {digest}\n"), {digest})

    def test_rotated_signers_are_all_compared(self):
        first, second = "a" * 64, "b" * 64
        output = (f"Signer (minSdkVersion=33 (dev release=true), maxSdkVersion=2147483647) certificate SHA-256 digest: {first}\n"
                  f"Signer (minSdkVersion=28, maxSdkVersion=32) certificate SHA-256 digest: {second}\n")
        self.assertEqual(signer_digests(output), {first, second})

    def test_scheme_label_from_ci(self):
        digest = "8b4fc57e978b391f8c94819fd91348966fde030b8bd7240a73b3d54ad9d48448"
        output = f"Number of signers: 1\nV2 Signer: certificate SHA-256 digest: {digest}\n"
        self.assertEqual(signer_digests(output), {digest})

    def test_source_stamp_or_malformed_digest_is_not_an_apk_signer(self):
        self.assertFalse(signer_digests(f"Source Stamp Signer certificate SHA-256 digest: {'a' * 64}\n"))
        self.assertFalse(signer_digests("Signer #1 certificate SHA-256 digest: abc\n"))
