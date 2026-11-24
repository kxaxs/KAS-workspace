from PIL import Image

src = 'C:\\Users\\kas\\Desktop\\android gui\\downloads\\Картинки\\Gemini_Generated_Image_j38kfxj38kfxj38k.jpg'
out = 'C:\\Users\\kas\\Desktop\\android gui\\unciv-work\\android\\Images.AbsoluteUnits\\TileSets\\AbsoluteUnits\\Units\\PlayerGodOfWar.png'

img = Image.open(src).convert('RGB')
W, H = img.size
px = img.load()

# Foreground = differs from the local background sampled at the row's edges.
fg = [[False]*W for _ in range(H)]
for y in range(H):
    row = fg[y]
    left = [px[x, y] for x in range(25)]
    right = [px[W-1-x, y] for x in range(25)]
    lr = sum(c[0] for c in left+right)//50
    lg = sum(c[1] for c in left+right)//50
    lb = sum(c[2] for c in left+right)//50
    for x in range(W):
        c = px[x, y]
        row[x] = (c[0]-lr)**2 + (c[1]-lg)**2 + (c[2]-lb)**2 > 30*30

rows = [sum(fg[y]) for y in range(H)]
bgc = px[0, 0]
ys = [y for y in range(H) if rows[y] > 100]
y0, y1 = ys[0], ys[-1]
cols = [sum(fg[y][x] for y in range(y0, y1+1)) for x in range(W)]
xs = [x for x in range(W) if cols[x] > 100]
x0, x1 = xs[0], xs[-1]
print('bbox', x0, y0, x1, y1)

crop = img.crop((x0, y0, x1+1, y1+1))
cw, ch = crop.size
print('crop', cw, ch)

TW, TH = 77, 100
scale = TH / ch
nw, nh = max(1, int(round(cw*scale))), TH
print('scaled', nw, nh)

scaled = crop.resize((nw, nh), Image.LANCZOS).convert('RGBA')
sp = scaled.load()
for y in range(nh):
    for x in range(nw):
        r, g, b, a = sp[x, y]
        if (r-bgc[0])**2 + (g-bgc[1])**2 + (b-bgc[2])**2 < 30*30:
            sp[x, y] = (0, 0, 0, 0)

# keep the central TW columns (the torso/head), which is the body of the robot
cx = (nw - TW)//2
canvas = scaled.crop((max(0, cx), 0, max(0, cx)+TW, nh))
canvas.save(out, 'PNG')
print('saved', out, canvas.size)