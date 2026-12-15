# cad run screen_ui.py <out.png> : a stand-in wall screen for renders
import sys
from PIL import Image, ImageDraw, ImageFont

W, H = 1280, 800
img = Image.new("RGB", (W, H), (10, 10, 12))
d = ImageDraw.Draw(img)
F = "C:/Windows/Fonts/segoeui.ttf"; FL = "C:/Windows/Fonts/segoeuil.ttf"
def f(size, light=False):
    return ImageFont.truetype(FL if light else F, size)

d.text((70, 90), "Thu, Dec 11", font=f(38), fill=(200, 200, 204))
d.text((64, 140), "7:42", font=f(150, True), fill=(242, 242, 244))
d.text((70, 345), "−2°C  Light snow", font=f(34), fill=(170, 170, 176))
d.line((70, 420, 400, 420), fill=(48, 48, 54), width=2)
d.text((70, 450), "4 things today", font=f(30), fill=(140, 140, 146))
d.line((470, 90, 470, 710), fill=(40, 40, 46), width=2)

rows = [("9:00", "Drop off recycling", "Before the truck", (96, 140, 230), True),
        ("11:30", "Call the dentist", "Book cleaning", (110, 190, 130), False),
        ("3:00", "Pick up groceries", "Milk, eggs, coffee", (170, 130, 220), False),
        ("6:30", "Dinner with Sam", "Their place", (230, 160, 80), False)]
y = 95
for t, title, sub, col, focus in rows:
    if focus:
        d.rounded_rectangle((585, y - 18, 1200, y + 118), 16, fill=(32, 34, 40))
    d.text((500, y), t, font=f(34, True), fill=(150, 150, 156))
    d.rectangle((605, y + 4, 611, y + 96), fill=col)
    d.text((635, y - 4), title, font=f(44), fill=(236, 236, 240))
    d.text((635, y + 54), sub, font=f(32), fill=(140, 140, 148))
    y += 160
img.save(sys.argv[1])
print("WROTE", sys.argv[1])
