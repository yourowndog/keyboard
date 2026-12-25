# The black carbon behind REDLINE: a 2 x 2 twill, lit from the left, from above and from the right.
# usage: carbon.py <out>
import os, sys
import numpy as np
from PIL import Image
OUT = sys.argv[1]
os.makedirs(OUT, exist_ok=True)
W, H, TOW = 1440, 1030, 20
y, x = np.mgrid[0:H, 0:W].astype(np.float32)
i, j = (x // TOW).astype(int), (y // TOW).astype(int)
warp = (i + j) % 4 < 2
u, v = (x % TOW) / TOW - .5, (y % TOW) / TOW - .5
rng = np.random.default_rng(4)
fibre_x, fibre_y = rng.normal(0, 1, W).astype(np.float32), rng.normal(0, 1, H).astype(np.float32)
# where a tow goes under its neighbour it falls away
run_warp, run_weft = ((y + x // TOW * TOW) % (4 * TOW)) / (2 * TOW) % 1 - .5, ((x + y // TOW * TOW) % (4 * TOW)) / (2 * TOW) % 1 - .5
for n, k in enumerate((-1., 0., 1.)):
    a = np.exp(-((u - k * .22) / .30) ** 2) * (1 + .10 * fibre_x[None, :]) * (1 - 1.2 * run_warp ** 2)
    b = np.exp(-((v + .1) / .34) ** 2) * (1 + .10 * fibre_y[:, None]) * np.exp(-((run_weft - k * .5) / .55) ** 2)
    s = np.where(warp, a * (.62 - .30 * abs(k)), b * (.42 + .34 * abs(k)))
    # one soft lamp that wanders across, and dark corners
    cx, cy = W * (.5 + .34 * k), H * .40
    lamp = np.exp(-(((x - cx) + (y - cy) * .45) / (W * .27)) ** 2) * np.exp(-((y - cy) / (H * .75)) ** 2)
    L = s * (.04 + .44 * lamp)
    L = .17 * np.tanh(L / .17)  # never as light as the signs on it
    L += rng.normal(0, .002, L.shape)
    rgb = np.stack([L * .98, L, L * 1.04], -1)
    Image.fromarray((np.clip(rgb, 0, 1) * 255).astype(np.uint8)).save(f'{OUT}/carbon{n}.webp', quality=82, method=6)
