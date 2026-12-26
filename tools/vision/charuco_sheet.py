"""Offline A4 target. Run this script with ReportLab, and pass the Python with OpenCV via --cv."""
import argparse
from pathlib import Path
import subprocess

from reportlab.lib.pagesizes import A4, landscape
from reportlab.lib.units import mm
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.pdfgen.canvas import Canvas

ROOT = Path(__file__).resolve().parents[2]
CODE = '''
from cv2 import aruco
dictionary=aruco.getPredefinedDictionary(aruco.DICT_5X5_100)
board=aruco.CharucoBoard((11,7),22.,14.,dictionary)
image=board.generateImage((242,154),marginSize=0,borderBits=1)
print("\\n".join("".join("1" if cell==0 else "0" for cell in row) for row in image))
'''


def draw(output, cv, fonts):
    # Build vector rectangles from the actual dictionary, without a printer-dependent bitmap.
    rows = subprocess.check_output([str(cv), "-B", "-c", CODE], text=True).splitlines()
    if len(rows) != 154 or any(len(row) != 242 or set(row) - set("01") for row in rows):
        raise ValueError("Unexpected board pattern")
    for name, file in (("Body", "Arial.ttf"), ("Bold", "Arial Bold.ttf")):
        pdfmetrics.registerFont(TTFont(name, str(fonts/file)))
    if output.exists():
        raise ValueError("Choose a new output")
    g = Canvas(str(output), pagesize=landscape(A4), invariant=1, pageCompression=1, lang="ru-RU",
               initialFontName="Body")
    g.setTitle("Temirobot NEXT · Мишень ChArUco 11 × 7")
    g.setAuthor("Temirobot")
    g.setSubject("A4 100% · DICT_5X5_100 · квадрат 22 мм · маркер 14 мм")
    g.setFillGray(0)
    g.setStrokeGray(0)
    # Combine contiguous cells in each row and identical runs across successive rows.
    live = {}
    for y, row in enumerate([*rows, '0'*242]):
        runs, left = set(), None
        for x, cell in enumerate(row+'0'):
            if cell == '1' and left is None:
                left = x
            if cell == '0' and left is not None:
                runs.add((left, x))
                left = None
        for k in list(live):
            if k not in runs:
                y0 = live.pop(k)
                g.rect((27.5+k[0])*mm, (182-y)*mm, (k[1]-k[0])*mm, (y-y0)*mm, stroke=0, fill=1)
        for k in sorted(runs):
            live.setdefault(k, y)

    def line(x, y, text, size, face="Body", right=False):
        width = pdfmetrics.stringWidth(text, face, size)/mm
        start = x-width if right else x
        if start < 10 or start+width > 287:
            raise ValueError(text)
        g.setFont(face, size)
        g.drawString(start*mm, y*mm, text)
        return start, start+width

    first = line(14, 196, "Temirobot  /  ChArUco  11 × 7", 14, "Bold")
    second = line(283, 196, "DICT_5X5_100     ·     Квадрат 22 мм     ·     Маркер 14 мм", 11, right=True)
    if first[1]+10 > second[0]:
        raise ValueError("Header width")
    line(14, 13.3, "A4   /   100 %   /   Печатать без подгонки", 10.3, "Bold")
    line(14, 8.5, "Проверьте размер сетки линейкой по обеим осям", 9.2)
    line(283, 13.3, "Сетка 242 × 154 мм", 10.3, "Bold", True)
    line(283, 8.5, "60 углов   ·   38 маркеров", 9.2, right=True)
    g.setLineWidth(.23*mm)
    g.line(98.5*mm, 12*mm, 198.5*mm, 12*mm)
    for i in range(11):
        x = (98.5+i*10)*mm
        g.line(x, 12*mm, x, (15.5 if i%5==0 else 13.7)*mm)
    g.setFont("Bold", 9)
    g.drawCentredString(148.5*mm, 7.5*mm, "100 мм")
    g.showPage()
    g.save()


if __name__ == "__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output",type=Path)
    parser.add_argument("--cv",type=Path,default=ROOT/".venv/bin/python")
    parser.add_argument("--fonts",type=Path,default=Path("/System/Library/Fonts/Supplemental"))
    args=parser.parse_args()
    draw(args.output,args.cv,args.fonts)
