# Pictures behind the letters

Sources of `app/src/main/assets/ime/theme/org.florisboard.themes/looks`, used by three looks of the hull board
([guide](../../docs/keyboard/hull-board.md#looks)). Each picture is made at three moments, 0 to 2, that the
app fades into each other. They cover the keys' part of the sheet, 475 by 340 units.

```
pip install bpy pillow numpy   # Python 3.13; bpy is Blender as a module
mkdir -p img
for k in 0 1 2; do python silk.py $k; python dial.py $k; done
python hall.py 1440 1030 96 -0.3 $PWD/img/hall0.png   # five minutes on four cores
python hall.py 1440 1030 96  0.0 $PWD/img/hall1.png
python hall.py 1440 1030 96  0.3 $PWD/img/hall2.png
python bake.py ../../app/src/main/assets/ime/theme/org.florisboard.themes/looks
```
