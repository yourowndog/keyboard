# Grades the renders of the blades and of the fire behind them, and writes them as the app's webp files.
# usage: bladesbake.py <in> <out>
import sys
import numpy as np
from PIL import Image
SRC, OUT = sys.argv[1:3]
SIZE = (1440, 1030)
# black steel that only knows red; fire that is hottest low behind the blades, and dark behind the digits at the top
STEEL = [(0, (2, 1, 1)), (.10, (12, 4, 5)), (.30, (40, 9, 12)), (.55, (88, 13, 16)), (.8, (190, 30, 26)), (1.1, (255, 104, 78))]
FIRE = [(0, (0, 0, 0)), (.2, (38, 3, 3)), (.45, (104, 9, 6)), (.7, (172, 24, 6)), (1., (246, 72, 10))]
for name, to in (('Q-1', 'blades0'), ('Q0', 'blades1'), ('Q1', 'blades2'), ('Qheat', 'fire')):
    # Rendered larger and scaled down: the edges are thinner than a pixel of the render.
    im = np.asarray(Image.open(f'{SRC}/{name}.png').convert('RGB').resize(SIZE, Image.LANCZOS)).astype(float) / 255
    if to == 'fire':
        y = np.linspace(50, 390, SIZE[1])[:, None]
        v, stops = (.55 * im[..., 0] + .9 * im[..., 1]) * np.interp(y, [50, 95, 150, 230, 390], [.50, .66, .92, 1., .8]), FIRE
    else:
        v, stops = im @ [.55, .25, .2] / .62, STEEL
    o = np.stack([np.interp(v, [s for s, _ in stops], [c[i] for _, c in stops]) for i in range(3)], -1)
    o += np.random.default_rng(1).normal(0, .6, o.shape[:2])[..., None] * (o.max(-1, keepdims=True) > 1.5)
    Image.fromarray(np.clip(o, 0, 255).astype(np.uint8)).save(f'{OUT}/{to}.webp', quality=88, method=6)
