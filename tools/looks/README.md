# Pictures behind the letters

Sources of `app/src/main/assets/ime/theme/org.florisboard.themes/looks`, used by two looks of the hull board
([guide](../../docs/keyboard/hull-board.md#looks)); the others are drawn by the app. Brimstone's blades are made with
the light on the left, above and on the right (0 to 2) and the app fades between them as the phone is tilted; the
fire is a picture of its own that is added to them. Vapor's moonlit hall comes in layers, a sky and a hall with
holes in it at two states of the water, made a little too large so that they can move apart. All cover the keys'
part of the sheet, 475 by 340 units.

```
pip install bpy pillow numpy   # Python 3.13; bpy is Blender as a module
mkdir -p img; LOOKS=../../app/src/main/assets/ime/theme/org.florisboard.themes/looks
for k in -1 0 1 heat; do python blades.py $PWD/img/B$k.png $k 1440 1030 160; done
python bladesbake.py img $LOOKS
python moon.py 1520 1090 16 0 $PWD/img/msky.png sky
python moon.py 1520 1090 80 -0.28 $PWD/img/mhall0.png hall   # five minutes on four cores
python moon.py 1520 1090 80  0.28 $PWD/img/mhall1.png hall
python moonbake.py img $LOOKS
```
