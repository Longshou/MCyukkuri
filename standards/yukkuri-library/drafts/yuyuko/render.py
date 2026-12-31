"""Render both adults at the same scale, paired by camera and expression."""
import argparse
from math import pi
from author import FORMS, OUT
from adult_sheets import ROOT, hat_detail, sheet

OUTPUT = ROOT / '.local/previews/yuyuko-curls'


def compare(title, views):
    centre = 8.28 if views[0][2] else 5.60
    sheet(OUTPUT/(title+'.png'), '幽幽子种', 'YUYUKO    /    '+title[3:], rows, views, 10.05, centre, '#994661')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--before-rev')
    args = parser.parse_args()
    current = ('A  蓬松散卷 · 立起三角巾', OUT / FORMS[0], None)
    if args.before_rev:
        rows = [('A  上一版', OUT / FORMS[0], args.before_rev), current]
    else:
        rows = [current, ('B  内收齐颊发 · 窄褶低帽', OUT / FORMS[1], None)]
    compare('01-额发与颊卷', [('正面', 'neutral', True, 0, .04), ('左前', 'neutral', True, .68, .19),
                         ('右前', 'neutral', True, -.62, .15)])
    compare('02-立起的三角巾与后发', [('正侧', 'neutral', True, pi/2, .025),
                              ('斜后', 'neutral', True, 2.45, .22), ('背面', 'neutral', True, pi, .11)])
    compare('03-摘帽对照', [('正面', 'neutral', False, 0, .09), ('斜前', 'neutral', False, -.72, .21),
                          ('斜后', 'neutral', False, 2.55, .48)])
    compare('04-进食表情', [('想吃', 'open_drool', True, -.27, .13), ('咀嚼', 'chewing_closed', True, .33, .09),
                         ('满足', 'satisfied', True, 0, .04)])
    hat_detail(OUTPUT/'05-三角巾.png', OUT / FORMS[0], '幽幽子种  /  三角巾',
               '底边折入帽檐，尖角立在帽冠前方。', '#994661')
