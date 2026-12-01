#!/usr/bin/env python3
"""Generate synthetic, original local import fixtures; never touches installed app data."""
import argparse
import hashlib
import json
import struct
import zlib
import zipfile
from pathlib import Path

def png(index):
    w,h = 240,320
    def chunk(kind,data):
        return struct.pack(">I",len(data))+kind+data+struct.pack(">I",zlib.crc32(kind+data)&0xffffffff)
    raw = bytearray()
    for y in range(h):
        raw.append(0)
        for x in range(w):
            # Each page has a distinctive count of dark vertical bars.
            bar = 20 <= y < 150 and any(20+i*35 <= x < 40+i*35 for i in range(index))
            raw.extend((35,45,60) if bar else (245,240,225))
    return b"\x89PNG\r\n\x1a\n"+chunk(b"IHDR",struct.pack(">IIBBBBB",w,h,8,2,0,0,0))+chunk(b"IDAT",zlib.compress(raw))+chunk(b"IEND",b"")

def epub(path):
    container = '<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="EPUB/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>'
    opf = '<?xml version="1.0" encoding="UTF-8"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="uid"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="uid">urn:uuid:11111111-2222-4333-8444-555555555555</dc:identifier><dc:title>椿阅验收夹具</dc:title><dc:language>zh</dc:language><meta property="dcterms:modified">2026-12-01T00:00:00Z</meta></metadata><manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/><item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/><item id="c2" href="c2.xhtml" media-type="application/xhtml+xml"/></manifest><spine><itemref idref="c1"/><itemref idref="c2"/></spine></package>'
    def page(title,body):
        return '<?xml version="1.0" encoding="UTF-8"?><html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>'+title+'</title></head><body>'+body+'</body></html>'
    with zipfile.ZipFile(path,"w") as z:
        z.writestr("mimetype","application/epub+zip",compress_type=zipfile.ZIP_STORED)
        z.writestr("META-INF/container.xml",container)
        z.writestr("EPUB/content.opf",opf)
        z.writestr("EPUB/nav.xhtml",page("目录",'<nav epub:type="toc"><ol><li><a href="c1.xhtml">第一章</a></li><li><a href="c2.xhtml">第二章</a></li></ol></nav>'))
        for n,title in [(1,"第一章"),(2,"第二章")]:
            z.writestr(f"EPUB/c{n}.xhtml",page(title,f"<h1>{title}</h1>"+"".join(f"<p>验收段落 {i:03d}：章节 {n}，中文、かな、English、😀。</p>" for i in range(1,81))))

def pdf(path):
    # Minimal two-page vector PDF with different visible page labels.
    objects=[b"<< /Type /Catalog /Pages 2 0 R >>",
             b"<< /Type /Pages /Kids [3 0 R 4 0 R] /Count 2 >>",
             b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 400] /Resources << /Font << /F1 5 0 R >> >> /Contents 6 0 R >>",
             b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 400] /Resources << /Font << /F1 5 0 R >> >> /Contents 7 0 R >>",
             b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>"]
    for i in (1,2):
        stream=f"BT /F1 24 Tf 30 330 Td (QA PAGE {i}) Tj ET".encode("ascii")
        objects.append(b"<< /Length "+str(len(stream)).encode()+b" >>\nstream\n"+stream+b"\nendstream")
    buf=bytearray(b"%PDF-1.4\n")
    offsets=[0]
    for i,obj in enumerate(objects,1):
        offsets.append(len(buf))
        buf.extend(f"{i} 0 obj\n".encode()+obj+b"\nendobj\n")
    xref=len(buf)
    buf.extend(f"xref\n0 {len(offsets)}\n0000000000 65535 f \n".encode())
    for offset in offsets[1:]:
        buf.extend(f"{offset:010d} 00000 n \n".encode())
    buf.extend(f"trailer\n<< /Size {len(offsets)} /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n".encode())
    path.write_bytes(buf)

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--out",type=Path,required=True)
    a=p.parse_args()
    a.out.mkdir(parents=True,exist_ok=False)
    epub(a.out/"fixture.epub")
    for name,encoding,body in [
        ("fixture-utf8.txt","utf-8","第一章\n中文、かな、English、😀。\n第二章\n"),
        ("fixture-gb18030.txt","gb18030","第一章\n中文编码测试。\n第二章\n"),
        ("fixture-shift-jis.txt","shift_jis","第一章\n日本語の文字コードテスト。\n第二章\n")]:
        (a.out/name).write_bytes((body*30).encode(encoding))
    with zipfile.ZipFile(a.out/"fixture.cbz","w") as z:
        for i in (1,2,3):
            z.writestr(f"{i:03d}.png",png(i))
    pdf(a.out/"fixture.pdf")
    files=[{"name":f.name,"bytes":f.stat().st_size,"sha256":hashlib.sha256(f.read_bytes()).hexdigest()} for f in sorted(a.out.iterdir())]
    (a.out/"FIXTURES.json").write_text(json.dumps({"synthetic":True,"files":files,"expected":{"epub_chapters":2,"cbz_pages":3,"pdf_pages":2}},indent=2)+"\n",encoding="utf-8")
    print("Generated six synthetic files; no reader acceptance inferred.")

if __name__=="__main__":
    main()
