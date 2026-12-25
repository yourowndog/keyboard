# Tones the moonlit hall and its sky so that white letters can stand on them, and writes the app's webp files.
# usage: moonbake.py <folder with msky.png, mhall0.png, mhall1.png> <out>
import os, sys
import numpy as np
from PIL import Image
SRC, OUT = sys.argv[1:3]
os.makedirs(OUT, exist_ok=True)


def tone(a, gain, knee, top, tint):
    """Keeps hue; everything brighter than the knee is pressed towards the top."""
    a = a * gain
    L = a @ np.array([.30, .59, .11], np.float32)
    k = np.where(L > knee, knee + (top - knee) * (1 - np.exp(-(L - knee) / (top - knee))), L)
    grey = L[..., None]
    a = (grey + (a - grey) * 1.5) * (k / np.maximum(L, .01))[..., None]
    # White that is only pressed down turns to dirty grey: let it go rose instead.
    pressed = (1 - k / np.maximum(L, .01))[..., None]
    neutral = np.clip(1 - 2.2 * (a.max(-1) - a.min(-1)) / np.maximum(a.max(-1), .01), 0, 1)[..., None]
    share = np.maximum(np.clip(pressed * 2.6, 0, .95), .95 * neutral * np.clip(grey * 6 - .8, 0, 1))
    return np.clip(a + (k[..., None] * tint - a) * share, 0, 1)


ROSE, LILAC = (np.array(c, np.float32) / (np.array(c) @ np.array([.30, .59, .11])) for c in ((1.0, .54, .72), (.90, .56, .96)))
for name, src, gain, knee, top, tint in (('sky', 'msky', .92, .38, .60, ROSE), ('hall0', 'mhall0', .72, .22, .50, LILAC), ('hall1', 'mhall1', .72, .22, .50, LILAC)):
    im = Image.open(f'{SRC}/{src}.png').convert('RGBA')
    a = np.asarray(im).astype(np.float32) / 255
    rgb = tone(a[..., :3], gain, knee, top, tint)
    if name != 'sky':
        # The lit door is the brightest thing there is, and stands between two keys.
        door = np.clip((a[..., :3].min(-1) - .62) / .1, 0, 1)[..., None]
        y, x = (np.mgrid[0:a.shape[0], 0:a.shape[1]] / np.array(a.shape[:2])[:, None, None])[..., None]
        door = door * (y < .36) * (abs(x - .5) < .03)
        rgb = rgb * (1 - door) + a[..., :3] * np.array([1, .86, .74], np.float32) * door
    out = np.concatenate([rgb, a[..., 3:]], -1)
    Image.fromarray((np.clip(out, 0, 1) * 255).astype(np.uint8)).convert('RGB' if name == 'sky' else 'RGBA').save(f'{OUT}/{name}.webp', quality=88, method=6)
