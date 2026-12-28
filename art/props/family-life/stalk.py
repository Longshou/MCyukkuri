#!/usr/bin/env python3
"""Shape of the stalk with children (user 12-28: shorter, short pedicels, grown and not bent from wire).

What makes a real truss (tomato, cherry) and the drawn ones (wiki/art-references EH16, EH31) look alive, and what stands for it here:
thick where it leaves the forehead and thin at its end; it climbs, tips over and hangs under the weight at its end; at every knot it
gives way a little to the other side of the child that hangs there, and is thicker; children hang alternately left and right on short
bent pedicels, the last two like a pair of cherries; a leaf below the first child, a curl of a tendril, a green cap on each child.

`stem.json` holds the taste (pitch along the stalk, bends, thickness, leaves), `build` makes from it one stalk per number of children:
points with their thickness in model units at the mother's size 1, relative to its root, forward is -Z. The game reads those points
(`stalks` in family.json) and only bends, cuts and colours them.
"""
import numpy as np


def knots(table, t, column=1):
    table = np.asarray(table, float)
    return np.interp(t, table[:, 0], table[:, column])


def side(count, index):
    """The child nearest the root hangs to her right, the next to the left and so on; an only child straight down from the end."""
    return 0 if count == 1 else 1 if (count-1-index) % 2 == 0 else -1


def build(stem, count, length, near, last=0):
    """One stalk: `length` along it (model units); one child at its end, the others evenly from `near` (share of the length) to `last` before the end."""
    shape = stem['shape']
    uneven = shape['uneven']
    places = np.r_[1.0, np.linspace(1-last, near, count-1)+np.array(uneven['place'][1:count])]
    t = np.unique(np.round(np.r_[np.linspace(0, 1, shape['points']), places], 6))
    keep = [0]
    for k in range(1, len(t)):  # a knot takes the place of an even point close to it
        if t[k]-t[keep[-1]] < .4/shape['points']:
            if np.any(np.isclose(t[k], places)):
                keep[-1] = k
        else:
            keep.append(k)
    t = t[keep]
    middle = (t[1:]+t[:-1])/2
    pitch = np.radians(knots(shape['pitch'], middle)+knots(shape['bends'], middle, 1))
    yaw = np.radians(knots(shape['bends'], middle, 2))
    for i in range(1, count):  # past a knot it leans away from the child there, and comes back
        gap = middle-places[i]
        yaw -= side(count, i)*np.radians(shape['give'])*np.sign(gap)*np.exp(-np.abs(gap)/.09)*(np.abs(gap) < .3)
    step = np.diff(t)*length
    d = np.c_[np.sin(yaw)*np.cos(pitch), np.sin(pitch), -np.cos(yaw)*np.cos(pitch)]*step[:, None]
    points = np.r_[[[0, 0, 0]], np.cumsum(d, axis=0)]
    radius = knots(shape['radius'], t)*shape['thick'][count-1]
    index = [int(np.argmin(np.abs(t-u))) for u in places]
    for k in index[1:]:
        radius[k] *= shape['knot']
    return dict(points=points, radius=radius, share=t, sockets=index, side=[side(count, i) for i in range(count)],
                drop=[round(stem['pedicel']['drop']*(uneven['drop'][i] if count > 1 else 1), 3) for i in range(count)])
