using System;
using System.IO;
using System.IO.Compression;
using System.Security.Cryptography;
using System.Text;

namespace IqraWin
{
    /// <summary>
    /// Ouvre la page scellée (page.bin) en mémoire : contrôle d'intégrité, déchiffrement, décompression.
    /// Format produit par tools/seal_windows.mjs : "IQW1" | iv (16) | hmac (32) | données chiffrées.
    /// </summary>
    internal static class Seal
    {
        private const int Header = 4 + 16 + 32;

        internal static byte[] Open()
        {
            byte[] blob;
            using (var s = typeof(Seal).Assembly.GetManifestResourceStream("page.bin"))
            {
                if (s == null) throw new InvalidDataException("contenu absent");
                using (var ms = new MemoryStream())
                {
                    s.CopyTo(ms);
                    blob = ms.ToArray();
                }
            }
            if (blob.Length <= Header || blob[0] != (byte)'I' || blob[1] != (byte)'Q' || blob[2] != (byte)'W' || blob[3] != (byte)'1')
                throw new InvalidDataException("format inconnu");

            byte[] key = SealKey.Key();
            int ctLen = blob.Length - Header;
            try
            {
                byte[] macKey;
                using (var sha = SHA256.Create())
                    macKey = sha.ComputeHash(Concat(key, Encoding.ASCII.GetBytes("iqra-mac")));
                byte[] calc;
                using (var h = new HMACSHA256(macKey))
                {
                    h.TransformBlock(blob, 4, 16, null, 0);
                    h.TransformFinalBlock(blob, Header, ctLen);
                    calc = h.Hash;
                }
                if (!SameBytes(calc, blob, 20)) throw new InvalidDataException("contrôle d'intégrité");

                var iv = new byte[16];
                Buffer.BlockCopy(blob, 4, iv, 0, 16);
                byte[] gz;
                using (var aes = Aes.Create())
                {
                    aes.Mode = CipherMode.CBC;
                    aes.Padding = PaddingMode.PKCS7;
                    aes.Key = key;
                    aes.IV = iv;
                    using (var dec = aes.CreateDecryptor())
                        gz = dec.TransformFinalBlock(blob, Header, ctLen);
                }
                using (var src = new MemoryStream(gz))
                using (var z = new GZipStream(src, CompressionMode.Decompress))
                using (var outp = new MemoryStream())
                {
                    z.CopyTo(outp);
                    return outp.ToArray();
                }
            }
            finally
            {
                Array.Clear(key, 0, key.Length);
            }
        }

        private static byte[] Concat(byte[] a, byte[] b)
        {
            var r = new byte[a.Length + b.Length];
            Buffer.BlockCopy(a, 0, r, 0, a.Length);
            Buffer.BlockCopy(b, 0, r, a.Length, b.Length);
            return r;
        }

        /// <summary>Comparaison en temps constant de calc avec les 32 octets de blob à partir de offset.</summary>
        private static bool SameBytes(byte[] calc, byte[] blob, int offset)
        {
            int diff = 0;
            for (int i = 0; i < 32; i++) diff |= calc[i] ^ blob[offset + i];
            return diff == 0;
        }
    }
}
