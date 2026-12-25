# Tones the moonlit hall and its sky so that white letters can stand on them, and writes the app's webp files.
# usage: moonbake.py <folder with msky.png, mhall0.png, mhall1.png> <out>
import os, sys
import numpy as np
from PIL import Image
SRC, OUT = sys.argv[1:3]
os.makedirs(OUT, exist_ok=True)


def tone(a, gain, knee, top):
    """Keeps hue; everything brighter than the knee is pressed towards the top."""
    a = a * gain
    L = a @ np.array([.30, .59, .11], np.float32)
    k = np.where(L > knee, knee + (top - knee) * (1 - np.exp(-(L - knee) / (top - knee))), L)
    grey = L[..., None]
    a = grey + (a - grey) * 1.18  # what is pressed down loses color; give it back
    return np.clip(a * (k / np.maximum(L, .01))[..., None], 0, 1)


for name, src, gain, knee, top in (('sky', 'msky', .80, .30, .50), ('hall0', 'mhall0', .72, .24, .52), ('hall1', 'mhall1', .72, .24, .52)):
    im = Image.open(f'{SRC}/{src}.png').convert('RGBA')
    a = np.asarray(im).astype(np.float32) / 255
    rgb = tone(a[..., :3], gain, knee, top)
    if name != 'sky':
        # The lit door is the brightest thing there is, and stands between two keys.
        door = np.clip((a[..., :3].min(-1) - .80) / .1, 0, 1)[..., None]
        y = np.arange(a.shape[0])[:, None, None] / a.shape[0]
        rgb = rgb * (1 - door * (y < .36)) + a[..., :3] * np.array([.98, .84, .72], np.float32) * door * (y < .36)
    out = np.concatenate([rgb, a[..., 3:]], -1)
    Image.fromarray((np.clip(out, 0, 1) * 255).astype(np.uint8)).convert('RGB' if name == 'sky' else 'RGBA').save(f'{OUT}/{name}.webp', quality=88, method=6)
