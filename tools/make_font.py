"""Build the bitmap atlas from an OFL Barlow Condensed Bold TTF. Requires Pillow."""
from pathlib import Path
import sys
from PIL import Image, ImageDraw, ImageFont

assets = Path(__file__).resolve().parents[1] / "app/src/main/assets"
font = ImageFont.truetype(sys.argv[1], 72)
width, height = 1024, 512
atlas = Image.new("RGBA", (width, height), (255, 255, 255, 0))
draw = ImageDraw.Draw(atlas)
base, descent = font.getmetrics()
records = [
    'info face="Barlow Condensed" size=72 bold=1 italic=0 unicode=1 stretchH=100 smooth=1 aa=1 padding=0,0,0,0 spacing=1,1',
    f"common lineHeight={base + descent} base={base} scaleW={width} scaleH={height} pages=1 packed=0",
    'page id=0 file="scoreboard.png"',
    "chars count=95",
]
for i, code in enumerate(range(32, 127)):
    character = chr(code)
    left, top, right, bottom = font.getbbox(character, anchor="ls")
    x, y = (i % 16) * 64 + 3, (i // 16) * 84 + 3
    glyph_width, glyph_height = right - left, bottom - top
    if glyph_height and glyph_width:
        draw.text((x - left, y - top), character, (255, 255, 255, 255), font=font, anchor="ls")
    records.append(f"char id={code} x={x} y={y} width={glyph_width} height={glyph_height} "
                   f"xoffset={left} yoffset={base + top} xadvance={round(font.getlength(character))} page=0 chnl=15")
atlas.save(assets / "scoreboard.png", optimize=True)
(assets / "scoreboard.fnt").write_text("\n".join(records) + "\n")
