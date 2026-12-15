#!/usr/bin/env python
"""Expectation entries of a scene's ``smoke['expect']``: ``AnyOf`` is one entry satisfied by any one of several patterns.
Each alternative is a separate regex, with its own flags and capture groups."""
import re


class AnyOf(tuple):
    """``AnyOf(a, b, ...)``: an expectation met when at least one of the patterns appears in the window."""

    def __new__(cls, *patterns):
        if len(patterns) < 2 or not all(isinstance(pattern, str) and pattern for pattern in patterns):
            raise ValueError('AnyOf needs at least two non-empty patterns')
        for pattern in patterns:
            re.compile(pattern)
        return super().__new__(cls, patterns)

    def __str__(self):
        return ' | '.join(f'/{pattern}/' for pattern in self)


def match(expectation, window):
    """The first matching alternative, if any, or a match for a plain regex expectation."""
    patterns = expectation if isinstance(expectation, AnyOf) else (expectation,)
    return next((hit for pattern in patterns if (hit := re.search(pattern, window))), None)


def missing(expectation, window):
    """The (stable reason, printed text) of an expectation the window does not meet, or None when it is met."""
    if match(expectation, window):
        return None
    if isinstance(expectation, AnyOf):
        text = f'missing any of {expectation}'
        return text, text
    return f'missing /{expectation}/', f'missing /{expectation}/'
