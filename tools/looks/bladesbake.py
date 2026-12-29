# Grades the renders of the blades and of the fire behind them, and writes them as the app's webp files.
# usage: bladesbake.py <in> <out>
import sys
import numpy as np
from PIL import Image
SRC, OUT = sys.argv[1:3]
SIZE = (1440, 1030)
# black steel that only knows red; fire that is hottest low behind the blades, and dark behind the digits at the top
STEEL = [(0, (2, 1, 1)), (.10, (12, 4, 5)), (.30, (40, 9, 12)), (.55, (88, 13, 16)), (.8, (190, 30, 26)), (1.1, (255, 104, 78))]
FIRE = [(0, (0, 0, 0)), (.2, (38, 3, 3)), (.45, (112, 8, 5)), (.72, (186, 24, 5)), (.95, (255, 58, 10)), (1.12, (255, 118, 44))]
for name, to in (('R-1', 'blades0'), ('R0', 'blades1'), ('R1', 'blades2'), ('Rheat', 'fire')):
    # Rendered larger and scaled down: the edges are thinner than a pixel of the render.
    im = np.asarray(Image.open(f'{SRC}/{name}.png').convert('RGB').resize(SIZE, Image.LANCZOS)).astype(float) / 255
    y = np.linspace(50, 390, SIZE[1])[:, None]
    if to == 'fire':
        v, stops = (.55 * im[..., 0] + .9 * im[..., 1]) * np.interp(y, [50, 95, 150, 230, 390], [.48, .64, .95, 1.12, .9]), FIRE
    else:
        # The edges flare among the points of the crown only, not down where the signs of the dock are.
        v, stops = np.minimum(im @ [.55, .25, .2] / .62, np.interp(y, [205, 275], [1.1, .6])), STEEL
    o = np.stack([np.interp(v, [s for s, _ in stops], [c[i] for _, c in stops]) for i in range(3)], -1)
    o += np.random.default_rng(1).normal(0, .6, o.shape[:2])[..., None] * (o.max(-1, keepdims=True) > 1.5)
    Image.fromarray(np.clip(o, 0, 255).astype(np.uint8)).save(f'{OUT}/{to}.webp', quality=88, method=6)
