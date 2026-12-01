import sys
from PIL import Image, ImageOps
import numpy as np

# (src box in PES 2048px, dest box in FTS 490px, rotate_deg (ccw), mirror)
# dest = (x0,y0,x1,y1) of FTS template slot
MAP = {
 # (PES src box @2048, FTS dest box @490, rotate degrees ccw, mirror)
 # body: PES top half (back + black band) -> FTS upper body; PES bottom half (front) -> FTS wide chest
 "body_top":  ((704,40,1350,994),   (175,0,322,187),   0, False),
 "body_front":((704,994,1350,1869), (156,186,335,363), 0, False),
 "collar":    ((672,1916,1376,1990),(322,0,335,111), 90, False),
 "longslv_R": ((0,118,696,666),   (4,4,153,121),   0, False),
 "longslv_L": ((1352,118,2048,666),(343,5,488,119), 0, False),
 "shortslv_R":((458,678,760,1230), (72,114,166,257),0, False),
 "shortslv_L":((1290,678,1590,1230),(326,114,421,257),0, False),
 # socks: PES top band -> FTS outer-inner side; left sock clockwise, right sock counter-clockwise
 "socks_R":   ((0,630,384,1172),   (9,261,151,360), -90, False),
 "socks_L":   ((1664,630,2048,1172),(341,261,482,360), 90, False),
 # shorts: hem (outer edge) -> bottom; left shorts ccw, right shorts cw
 "shorts_R":  ((40,1175,650,1920), (2,366,216,488),  90, False),
 "shorts_L":  ((1398,1175,2008,1920),(277,368,488,488),-90, False),
}

BG = (29,64,116)
def bleed_fix(img, bg, tol=24):
    """Replace ONLY the exact template-background colour that touches the crop border (never kit colours)."""
    from scipy import ndimage
    a = np.array(img).astype(int)
    isbg = np.abs(a-np.array(bg)).sum(-1) < tol
    if not isbg.any() or isbg.all(): return img
    lab, n = ndimage.label(isbg)
    edge = set(np.unique(np.concatenate([lab[0], lab[-1], lab[:,0], lab[:,-1]]))) - {0}
    isbg = np.isin(lab, list(edge))
    isbg = ndimage.binary_dilation(isbg, iterations=2)   # anti-aliased edge pixels
    idx = ndimage.distance_transform_edt(isbg, return_distances=False, return_indices=True)
    return Image.fromarray(np.array(img)[idx[0], idx[1]])


SLEEVE_POLY_R = [(14,222),(604,154),(640,118),(665,125),(678,136),(688,159),(696,201),
                 (696,527),(688,588),(678,625),(672,652),(640,666),(604,630),(14,563)]

def extend_outwards(a, inside):
    """Fill pixels outside 'inside' by copying the nearest inside pixel in the same column (keeps vertical bars
    straight); columns with no inside pixel are then filled from the nearest inside pixel in the same row."""
    a = a.copy(); ok = inside.copy(); h, w = ok.shape
    for x in range(w):
        ys = np.flatnonzero(ok[:, x])
        if len(ys) == 0: continue
        miss = np.flatnonzero(~ok[:, x])
        pos = np.searchsorted(ys, miss); lo = ys[np.clip(pos-1, 0, len(ys)-1)]; hi = ys[np.clip(pos, 0, len(ys)-1)]
        near = np.where(np.abs(miss-lo) <= np.abs(hi-miss), lo, hi)
        a[miss, x] = a[near, x]; ok[miss, x] = True
    for y in range(h):
        xs = np.flatnonzero(ok[y])
        if len(xs) == 0: continue
        miss = np.flatnonzero(~ok[y])
        if len(miss) == 0: continue
        pos = np.searchsorted(xs, miss); lo = xs[np.clip(pos-1, 0, len(xs)-1)]; hi = xs[np.clip(pos, 0, len(xs)-1)]
        near = np.where(np.abs(miss-lo) <= np.abs(hi-miss), lo, hi)
        a[y, miss] = a[y, near]
    return a

SHORTS_POLY_R = [(66,1254),(650,1254),(650,1886),(66,1886)]   # real sewn area of the PES shorts (outside = dotted margin / shading)
SHORT_POLY_R = [(458,737),(668,713),(703,677),(731,691),(747,717),(760,762),(760,1089),
                (747,1166),(739,1206),(703,1227),(668,1190),(458,1168)]

def complete_piece(piece, src, poly, mirror, inset=0):
    """Anything outside the real piece shape (or in its outer 'inset' px) is PES background/shading ->
    replaced by extending the piece's own colours outwards."""
    from PIL import ImageDraw
    from scipy import ndimage
    x0, y0 = src[0], src[1]
    pts = [((2048-x if mirror else x)-x0, y-y0) for x,y in poly]
    m = Image.new("L", piece.size, 0); ImageDraw.Draw(m).polygon(pts, fill=255)
    inside = np.array(m) > 0
    if inset: inside = ndimage.binary_erosion(inside, structure=np.ones((3,3)), iterations=inset, border_value=0)
    return Image.fromarray(extend_outwards(np.array(piece), inside))

def convert(pes_path, tpl_path, out_path, size=512, sharpen=False):
    from scipy import ndimage
    from PIL import ImageFilter
    pes = Image.open(pes_path).convert("RGB")
    side = min(pes.size)                       # texture is square; ignore a footer bar below it
    pes = pes.crop((0,0,side,side)).resize((2048,2048), Image.LANCZOS) if pes.size != (2048,2048) else pes
    tpl0 = Image.open(tpl_path).convert("RGBA")
    k = size / tpl0.size[0]                      # compose directly at final size: one resample only
    tpl = tpl0.resize((size, size), Image.NEAREST)
    out = Image.new("RGBA", (size, size), (0,0,0,0))
    for name,(src,dst,rot,mir) in MAP.items():
        piece = bleed_fix(pes.crop(src), BG)
        if name.startswith('longslv'): piece = complete_piece(piece, src, SLEEVE_POLY_R, name.endswith('_L'))
        if name.startswith('shorts_'): piece = complete_piece(piece, src, SHORTS_POLY_R, name.endswith('_L'))
        if name.startswith('shortslv'): piece = complete_piece(piece, src, SHORT_POLY_R, name.endswith('_L'), inset=18)
        if rot: piece = piece.rotate(rot, expand=True)
        if mir: piece = ImageOps.mirror(piece)
        d = [round(v*k) for v in dst]
        w,h = d[2]-d[0], d[3]-d[1]
        piece = piece.resize((w,h), Image.LANCZOS).convert("RGBA")
        out.paste(piece,(d[0],d[1]))
    t = np.array(tpl).astype(int)
    keep = (765 - t[...,:3].sum(-1)) > 100       # not the template's white background
    o = np.array(out); o[...,3] = np.where(keep, o[...,3], 0)
    # 1-2 px gaps left by rounding the slot boxes: copy the nearest opaque pixel (never farther than 3 px)
    opaque = o[...,3] > 0
    holes = keep & ~opaque
    if holes.any() and opaque.any():
        dist, idx = ndimage.distance_transform_edt(~opaque, return_indices=True)
        fill = holes & (dist <= 3)
        o[fill] = o[idx[0][fill], idx[1][fill]]
    # slots 6, 7, 8 (badges / kit logo) and 9, 10 (number colours) stay empty
    for x0,y0,x1,y1 in [(10,135,60,190),(10,198,60,250),(432,138,482,186),(446,238,486,258)]:
        o[round(y0*k):round(y1*k), round(x0*k):round(x1*k), 3] = 0
    o[o[...,3]==0] = 0
    res = Image.fromarray(o.astype("uint8"),"RGBA")
    if sharpen:  # keeps thin lines (stripes, 3-stripe band) crisp
        rgb = res.convert("RGB").filter(ImageFilter.UnsharpMask(radius=1.2, percent=120, threshold=2))
        res = Image.merge("RGBA", (*rgb.split(), res.split()[3]))
    res.save(out_path)
    return res

if __name__=="__main__":
    convert(sys.argv[1], sys.argv[2], sys.argv[3])
