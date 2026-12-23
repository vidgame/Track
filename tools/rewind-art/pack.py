"""Range les rendus de out/ dans l'app : images WebP dans assets/rewind, police étroite dans res/font.
usage : python pack.py [chemin de Roboto variable .ttf]   (Pillow ; fontTools pour la police)"""
import glob, os, sys
from PIL import Image, ImageFilter
here = os.path.dirname(os.path.abspath(__file__))
app = os.path.join(here, '..', '..', 'app', 'src', 'main')
def save(image, name, quality): image.save(os.path.join(app, 'assets', 'rewind', name + '.webp'), 'WEBP', quality=quality, method=6)
for source, name in (('s-bar', 'bar'), ('s-kettle', 'kettlebell'), ('s-chrono', 'stopwatch'), ('s-wall', 'pegboard')):
    save(Image.open(f'{here}/out/{source}.png').convert('RGB'), name, 82)
for path in glob.glob(f'{here}/out/m??-?.png'):
    save(Image.open(path).convert('RGB').resize((360, 360), Image.LANCZOS), 'month-' + os.path.basename(path)[1:5], 80)
# Disque et broche du calendrier : l'ombre portée est dans l'image, sur un carré 1,5 fois plus large que l'objet.
for name in ('disc', 'peg'):
    item = Image.open(f'{here}/out/{name}.png').convert('RGBA').resize((160, 160), Image.LANCZOS)
    alpha = Image.new('L', (240, 240)); alpha.paste(item.getchannel('A'), (40 - 14, 40 + 25))
    shadow = Image.new('RGBA', (240, 240)); shadow.putalpha(alpha.filter(ImageFilter.GaussianBlur(9)).point(lambda a: int(a * .75)))
    shadow.alpha_composite(item, (40, 40)); save(shadow, name, 88)
if len(sys.argv) > 1:
    from fontTools import subset, ttLib
    from fontTools.varLib import instancer
    font = instancer.instantiateVariableFont(ttLib.TTFont(sys.argv[1]), {'wght': 900, 'wdth': 75, **({'ital': 0})}, inplace=False)
    options = subset.Options(); options.layout_features = ['kern', 'mark', 'mkmk', 'ccmp', 'locl']; options.name_IDs = [0, 1, 2, 3, 4, 5, 6, 13, 14]
    cut = subset.Subsetter(options); cut.populate(unicodes=[*range(0x20, 0x180), *range(0x2010, 0x2030), 0x202F, 0x20AC, 0x2212]); cut.subset(font)
    font.save(os.path.join(app, 'res', 'font', 'rewind_display.ttf'))
