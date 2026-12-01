#!/usr/bin/env python3
"""Independent standard-library structural checks for synthetic import fixtures."""
import hashlib
import json
import struct
import sys
import xml.etree.ElementTree as ET
import zipfile
import zlib
from pathlib import Path

def verify(folder):
    manifest = json.loads((folder/"FIXTURES.json").read_text(encoding="utf-8"))
    expected = {"fixture.epub","fixture-utf8.txt","fixture-gb18030.txt","fixture-shift-jis.txt","fixture.cbz","fixture.pdf"}
    assert manifest["synthetic"] is True
    assert {e["name"] for e in manifest["files"]} == expected
    assert len(manifest["files"]) == 6
    for entry in manifest["files"]:
        data = (folder/entry["name"]).read_bytes()
        assert len(data) == entry["bytes"]
        assert hashlib.sha256(data).hexdigest() == entry["sha256"]
    with zipfile.ZipFile(folder/"fixture.epub") as z:
        assert z.testzip() is None
        first = z.infolist()[0]
        assert first.filename == "mimetype" and first.compress_type == zipfile.ZIP_STORED
        assert z.read("mimetype") == b"application/epub+zip"
        for name in z.namelist():
            if name.endswith((".xml",".xhtml",".opf")):
                ET.fromstring(z.read(name))
        opf = ET.fromstring(z.read("EPUB/content.opf"))
        assert len(opf.findall("{*}spine/{*}itemref")) == 2
    for name,encoding in [("fixture-utf8.txt","utf-8"),("fixture-gb18030.txt","gb18030"),("fixture-shift-jis.txt","shift_jis")]:
        data = (folder/name).read_bytes()
        decoded = data.decode(encoding)
        assert decoded.encode(encoding) == data
        assert "第一章" in decoded and "第二章" in decoded
    with zipfile.ZipFile(folder/"fixture.cbz") as z:
        assert z.testzip() is None
        assert z.namelist() == ["001.png","002.png","003.png"]
        for i,name in enumerate(z.namelist(),1):
            data = z.read(name)
            assert data[:8] == b"\x89PNG\r\n\x1a\n"
            offset=8
            payload=[]
            width=height=0
            ended=False
            while offset<len(data):
                n=struct.unpack_from(">I",data,offset)[0]
                kind=data[offset+4:offset+8]
                chunk=data[offset+8:offset+8+n]
                crc=struct.unpack_from(">I",data,offset+8+n)[0]
                assert zlib.crc32(kind+chunk)&0xffffffff == crc
                if kind==b"IHDR":
                    width,height,depth,color,*rest=struct.unpack(">IIBBBBB",chunk)
                    assert (width,height,depth,color)==(240,320,8,2)
                elif kind==b"IDAT":
                    payload.append(chunk)
                elif kind==b"IEND":
                    ended=True
                offset+=12+n
            assert ended and offset==len(data)
            raw=zlib.decompress(b"".join(payload))
            assert len(raw)==height*(1+width*3)
            row=raw[30*(1+width*3):31*(1+width*3)]
            assert row[0]==0
            assert sum(row[1+x*3:4+x*3]==bytes((35,45,60)) for x in range(width))==20*i
    pdf=(folder/"fixture.pdf").read_bytes()
    assert pdf.startswith(b"%PDF-1.4") and pdf.rstrip().endswith(b"%%EOF")
    assert b"/Count 2" in pdf and b"(QA PAGE 1)" in pdf and b"(QA PAGE 2)" in pdf
    # This only checks cross-reference offsets, not PDF rendering or Android import.
    start=int(pdf.split(b"startxref\n")[-1].splitlines()[0])
    assert pdf[start:start+4]==b"xref"
    entries=pdf[start:].splitlines()[3:10]
    for i,line in enumerate(entries,1):
        offset=int(line.split()[0])
        assert pdf[offset:].startswith(f"{i} 0 obj\n".encode())
    print("PASS: six synthetic fixtures, hashes, EPUB XML, TXT encoding, PNG pixels, PDF xref; no Android acceptance")

if __name__=="__main__":
    verify(Path(sys.argv[1]))
