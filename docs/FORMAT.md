# Optical format and envelope

SIGIL v1 stores an envelope inside an optical page. The envelope carries the public fields, encrypted content and optional signature. The page carries the geometry identifier, a fragment of the envelope and the information needed to detect and correct reading errors.

The Android editor writes text through `Envelope.createText`. The author, public message, private text and private note together may occupy 320 UTF-8 bytes, including at most 48 bytes for the author. The encoder chooses a grid large enough for the final envelope and verifies that the page count equals one. The underlying reader also understands earlier multipart envelopes.

## Binary conventions

All multibyte integers are big-endian. Each string starts with a signed 32-bit byte length followed by strictly validated UTF-8. Existing style identifiers retain their meaning. Incompatible changes require a new version or magic value.

### Envelope · SGLE

Fields appear in the following order.

| Field | Encoding |
| --- | --- |
| Magic, version | Four ASCII bytes `SGLE`, then uint8 `1` |
| Flags | uint8 bitmask. Encrypted = 1, compressed = 2, signed = 4 |
| Argon2id profile | uint8. 0 = 32 MiB / 3 passes, 1 = 64 MiB / 3 passes, 2 = 128 MiB / 4 passes |
| Reserved | uint8 zero |
| Created | int64 Unix time in milliseconds |
| Author | String, protocol limit 128 bytes |
| Public message | String, protocol limit 4,096 bytes |
| Salt, nonce | 16 bytes and 12 bytes, present when encrypted |
| Ed25519 public key | 32 bytes, present when signed |
| Body length, body | int32 byte count followed by that many bytes |
| Ed25519 signature | 64 bytes, present when signed |
| SHA-256 | 32 bytes over all preceding bytes |

The writer serializes the private fields, optionally applies DEFLATE if it makes the body smaller, then encrypts with AES-256-GCM. The whole header through the body length serves as authenticated additional data (AAD). The body includes the 128-bit GCM tag. A public-only envelope contains an empty private payload and opens without a password.

Argon2id version `0x13` uses one lane and returns a 32-byte key. Each encryption draws a fresh salt and nonce from `SecureRandom`. Readers accept only the three defined profiles. When signing is enabled, Ed25519 covers the header and body, including the embedded public key. The SHA-256 trailer detects corruption. Attributing a valid signature to a person also requires an independently trusted key fingerprint.

| Body field | Encoding |
| --- | --- |
| Content version | uint8 `1` |
| Private text | String |
| Metadata | uint8 entry count, followed by string key and string value for each entry, written in sorted key order |
| Legacy attachments | uint8 file count, followed by name, MIME type, int32 byte count and file bytes for each entry |

New codes have zero attachments. The editor uses `note` for the optional private note. The legacy body reader allows up to 8 MiB of decompressed content, 16 files and 32 metadata entries. The inflater bounds its output and requires a complete stream with no trailing bytes.

### Optical page · SGF1

| Field | Encoding |
| --- | --- |
| Magic | Four ASCII bytes `SGF1` |
| Style | uint8. 0 = ASTER, 1 = PRISM, 2 = FLOW, 3 = MAZE, 4 = WEAVE |
| Grid index | uint8. Indices 0 through 4 select 33, 49, 65, 81 or 97 cells per side |
| Correction profile | uint8. Indices 0 through 2 select 24, 48 or 72 parity bytes per block |
| Reserved | uint8 zero |
| Bundle ID | First 16 bytes of SHA-256 over the complete envelope, including its trailer |
| Page index, page count | Two uint16 values. The index is zero-based |
| Full envelope size | int32 byte count |
| Chunk length, chunk | uint16 byte count followed by that many bytes |
| CRC-32 | uint32 over the 34 metadata bytes and chunk |

Each page adds 38 bytes of overhead. New codes use index zero and count one. The older multipart format supports up to 16,384 pages. The reader checks fragment lengths, the expected page count and bundle identifiers. After assembly it checks the bundle ID, envelope format, SHA-256 trailer and any signature.

## Geometry

The normalized canvas is 1024 × 1024. The four marker centers are (512, 92), (932, 512), (512, 932) and (92, 512). In ASTER, PRISM and FLOW the concentric dark, light and dark discs have radii 29, 19 and 9 with a clear area out to radius 36. MAZE and WEAVE use radii 33, 22 and 10 with a clear area out to 41 and decorative petals beyond it. The scanner can also read earlier ornaments with the smaller markers.

For a grid of side `n`, the pitch is `p = 660 / (n - 1)`. Traverse the grid in row-major order. Begin at `x = (col - (n - 1)/2) * p` and `y = (row - (n - 1)/2) * p`, then apply the transform for the selected style.

| Style | Transformed cell center | Encoding |
| --- | --- | --- |
| ASTER | Add `p/4` to x on even rows, subtract it on odd rows, multiply y by 0.93 | Dark hexagonal dot for 1, background for 0 |
| PRISM | `((x-y)/√2, (x+y)/√2)` | Dark diamond for 1, background for 0 |
| FLOW | `(x, y + sin(x/75) * p * 0.36)` | Dark dash for 1, background for 0 |
| MAZE | `(x, y)` | Two quarter-circles of radius `p/2` per cell |
| WEAVE | `(x, y)` | Two diagonal strokes per cell |

Keep the transformed points at or inside radius 330, then add 512 to each coordinate. For `N` retained points, start with `step = floor(N * 0.61803398875)` and increment until `gcd(step, N) = 1`. Bit `i` occupies `points[(i * step) mod N]`. Bytes run most significant bit first.

MAZE and WEAVE encode 0 by joining the north and west edge midpoints and the south and east midpoints. Encoding 1 exchanges the east and west connections. In MAZE the paired intensity samples are offset from the center by `p * (0.5 - 0.5/√2)` along each axis. In WEAVE the corresponding offset is `p/4`. Both values draw continuous linework. The decoder compares interior samples on the candidate paths and can refine its sampling grid using the endpoints shared by both values.

Ornament stroke width is `p * 0.26 * weight / 0.76`. Earlier renderings used 0.18 in place of 0.26. PNG and SVG share the same coordinates. Color and stroke width are rendering settings within the same style identifier.

## Reed–Solomon correction and whitening

A layout has `floor(N/8)` whole codeword bytes. Divide these into blocks of up to 255 bytes. Include a final short block only when its length exceeds `parity + 8`. Each block reserves 24, 48 or 72 parity bytes. The field is ZXing's `GenericGF.DATA_MATRIX_FIELD_256`.

Pad the packet with zeros to fill the data portion of the blocks. XOR each data byte with a deterministic mask before generating parity. The zero-based byte index `i` counts data bytes across all blocks. Arithmetic below wraps at 32 bits and `>>>` is an unsigned right shift.

```text
x = (i + 1) * 0x45d9f3b
x = (x XOR (x >>> 16)) * 0x45d9f3b
mask = (x XOR (x >>> 16) XOR 0xA7) AND 255
```

Append each block's parity to its data bytes and concatenate the blocks. For any cells left after the last block, bit `i` takes the low bit of `mask(i)`, now using the cell's bit index. Each block corrects up to half its parity count in unknown byte errors. The reader corrects the blocks, unmasks the data and verifies the page metadata and CRC before accepting a page.
