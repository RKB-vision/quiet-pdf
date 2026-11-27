from pathlib import Path

pages = [
    ("A quieter way to read", ["Welcome to Quiet PDF.", "There are no ads, accounts, or uploads.", "Swipe left to turn the page, or use the arrows."]),
    ("Make it yours", ["Pinch or double-tap to zoom.", "Tap the star to bookmark your place.", "Open the reader menu for night mode and full screen."]),
    ("Find what you need", ["Tap the page counter to jump to any page.", "Use Pages to see thumbnails at a glance.", "Try searching for the word Quiet on Android 15 or newer."]),
]
objects = [b'<< /Type /Catalog /Pages 2 0 R >>', b'<< /Type /Pages /Count 3 /Kids [5 0 R 7 0 R 9 0 R] >>',
           b'<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>', b'<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >>']
for number, (heading, lines) in enumerate(pages, 1):
    def text(font, size, x, y, value):
        return f'BT /{font} {size} Tf {x} {y} Td ({value}) Tj ET\n'
    stream = '0.92 0.97 0.95 rg 0 0 540 700 re f\n0.1 0.21 0.18 rg\n'
    stream += text('B', 13, 42, 645, 'QUIET PDF  /  SAMPLE DOCUMENT')
    stream += text('B', 33, 42, 555, heading)
    for i, line in enumerate(lines):
        stream += text('R', 15, 42, 485-31*i, line)
    stream += '0.48 0.69 0.61 RG 42 90 m 498 90 l S\n'
    stream += text('R', 12, 42, 64, f'QUIET PDF  /  {number} of 3')
    objects.append(f'<< /Type /Page /Parent 2 0 R /MediaBox [0 0 540 700] /Resources << /Font << /R 3 0 R /B 4 0 R >> >> /Contents {len(objects)+2} 0 R >>'.encode())
    stream = stream.encode('ascii')
    objects.append(f'<< /Length {len(stream)} >>\nstream\n'.encode()+stream+b'endstream')
pdf = bytearray(b'%PDF-1.4\n%\xe2\xe3\xcf\xd3\n')
offsets = []
for index, obj in enumerate(objects, 1):
    offsets.append(len(pdf))
    pdf.extend(f'{index} 0 obj\n'.encode()+obj+b'\nendobj\n')
xref = len(pdf)
pdf.extend(f'xref\n0 {len(objects)+1}\n0000000000 65535 f \n'.encode())
for offset in offsets:
    pdf.extend(f'{offset:010d} 00000 n \n'.encode())
pdf.extend(f'trailer\n<< /Size {len(objects)+1} /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n'.encode())
destination = Path(__file__).parent / 'app/src/main/assets/sample.pdf'
destination.parent.mkdir(parents=True, exist_ok=True)
destination.write_bytes(pdf)
