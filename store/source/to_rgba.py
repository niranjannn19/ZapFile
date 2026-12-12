"""Turns an 8-bit RGB PNG into a 32-bit RGBA PNG (fully opaque), as Google Play asks for the app icon.
Usage: python to_rgba.py icon-512.png"""
import struct
import sys
import zlib

path = sys.argv[1]
data = open(path, 'rb').read()
assert data[:8] == b'\x89PNG\r\n\x1a\n'
pos, chunks = 8, []
while pos < len(data):
    length, kind = struct.unpack('>I4s', data[pos:pos + 8])
    chunks.append((kind, data[pos + 8:pos + 8 + length]))
    pos += 12 + length
ihdr = dict(chunks)[b'IHDR']
width, height, depth, color = struct.unpack('>IIBB', ihdr[:10])
if color == 6:
    print('already RGBA'); sys.exit()
assert depth == 8 and color == 2, (depth, color)
raw = zlib.decompress(b''.join(c for k, c in chunks if k == b'IDAT'))
stride, bpp = width * 3, 3
rows, prev = [], bytearray(stride)
for y in range(height):
    f = raw[y * (stride + 1)]
    line = bytearray(raw[y * (stride + 1) + 1:(y + 1) * (stride + 1)])
    for i in range(stride):
        a = line[i - bpp] if i >= bpp else 0
        b = prev[i]
        c = prev[i - bpp] if i >= bpp else 0
        if f == 1: line[i] = (line[i] + a) & 255
        elif f == 2: line[i] = (line[i] + b) & 255
        elif f == 3: line[i] = (line[i] + (a + b) // 2) & 255
        elif f == 4:
            p = a + b - c
            pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
            line[i] = (line[i] + (a if pa <= pb and pa <= pc else b if pb <= pc else c)) & 255
    rows.append(line)
    prev = line
out = bytearray()
for line in rows:
    out.append(0)
    for i in range(0, stride, 3):
        out += line[i:i + 3] + b'\xff'


def chunk(kind, body):
    return struct.pack('>I', len(body)) + kind + body + struct.pack('>I', zlib.crc32(kind + body) & 0xffffffff)


png = b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', width, height, 8, 6, 0, 0, 0)) + \
    chunk(b'IDAT', zlib.compress(bytes(out), 9)) + chunk(b'IEND', b'')
open(path, 'wb').write(png)
print('RGBA', width, height)
