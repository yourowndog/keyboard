# Writes the silk and the dial as the app's webp files.
from PIL import Image
import os,sys
import numpy as np
W,H=1440,1030
OUT=sys.argv[1]
os.makedirs(OUT,exist_ok=True)
for k in range(3):
    for n in('silk','dial'):
        im=Image.open(f'img/{n}{k}.png').convert('RGB').resize((W,H))
        im.save(f'{OUT}/{n}{k}.webp',quality=86,method=6)
