# Grades the renders of the blades and of the fire behind them, and writes them as the app's webp files.
# usage: bladesbake.py <in> <out>
import sys
import numpy as np
from PIL import Image
SRC, OUT = sys.argv[1:3]
# black steel that only knows red; fire that stays dark enough for the digits on it
STEEL = [(0, (2, 1, 1)), (.10, (9, 3, 4)), (.30, (30, 7, 10)), (.55, (74, 9, 14)), (.8, (190, 22, 24)), (1.1, (255, 96, 72))]
FIRE = [(0, (0, 0, 0)), (.2, (34, 2, 4)), (.45, (92, 6, 8)), (.7, (150, 14, 8)), (1., (226, 56, 14))]
for name, to in (('B-1', 'blades0'), ('B0', 'blades1'), ('B1', 'blades2'), ('Bheat', 'fire')):
    im = np.asarray(Image.open(f'{SRC}/{name}.png').convert('RGB')).astype(float) / 255
    if to == 'fire':
        v = im[..., 0] + .6 * im[..., 1]
        v = v * np.interp(np.linspace(0, 1, v.shape[0])[:, None], [0, .10, .32, 1], [.42, .52, .62, .66])
        stops = FIRE
    else:
        v, stops = im @ [.55, .25, .2] / .62, STEEL
    o = np.stack([np.interp(v, [s for s, _ in stops], [c[i] for _, c in stops]) for i in range(3)], -1)
    o += np.random.default_rng(1).normal(0, .6, o.shape[:2])[..., None] * (o.max(-1, keepdims=True) > 1.5)
    Image.fromarray(np.clip(o, 0, 255).astype(np.uint8)).save(f'{OUT}/{to}.webp', quality=88, method=6)
