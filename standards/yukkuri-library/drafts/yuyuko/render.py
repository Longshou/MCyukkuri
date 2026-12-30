"""Render both adults at the same scale, paired by camera and expression."""
import argparse
from math import pi
from author import FORMS, OUT
from adult_sheets import ROOT, sheet

OUTPUT = ROOT / '.local/previews/yuyuko-pair'
ROWS = [('A  外翻短卷发 · 宽褶软帽', OUT / FORMS[0], None),
        ('B  内收齐颊发 · 窄褶低帽', OUT / FORMS[1], None)]


def compare(title, views):
    sheet(OUTPUT/(title+'.png'), '幽幽子种', 'YUYUKO    /    '+title[3:], ROWS, views, 9.85, 7.30, '#994661')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--before-rev')
    args = parser.parse_args()
    if args.before_rev:
        sheet(OUTPUT/'00-A版卷发精修.png', '幽幽子种', 'YUYUKO    /    A 版卷发精修',
              [('A  初版', OUT / FORMS[0], args.before_rev), ('A  精修', OUT / FORMS[0], None)],
              [('正面', 'neutral', True, 0, .04), ('斜前', 'neutral', True, -.62, .18),
               ('斜后', 'neutral', True, 2.53, .21)], 9.85, 7.30, '#994661')
    compare('01-成体对照', [('正面', 'neutral', True, 0, .04), ('斜前', 'neutral', True, .68, .19),
                         ('正侧', 'neutral', True, pi/2, .06)])
    compare('02-后发与帽冠', [('背面', 'neutral', True, pi, .11), ('斜后', 'neutral', True, 2.45, .22),
                          ('俯视', 'neutral', True, -.52, .85)])
    compare('03-摘帽对照', [('正面', 'neutral', False, 0, .09), ('斜前', 'neutral', False, -.72, .21),
                          ('斜后', 'neutral', False, 2.55, .48)])
    compare('04-进食表情', [('想吃', 'open_drool', True, -.27, .13), ('咀嚼', 'chewing_closed', True, .33, .09),
                         ('满足', 'satisfied', True, 0, .04)])
