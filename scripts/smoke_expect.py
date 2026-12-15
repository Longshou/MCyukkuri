#!/usr/bin/env python
"""Expectation entries of a scene's ``smoke['expect']`` beyond a plain regex: ``AnyOf`` is one entry satisfied by any one
of several patterns (legitimate alternative endings of the same beat). It is a ``str`` holding the alternation, so every
reader that treats an expectation as a pattern (``re.search``, the spec comparison against origin/main, the intake and
index scripts) keeps working; only the failure text names the alternatives."""
import re


class AnyOf(str):
    """``AnyOf(a, b, ...)``: an expectation met when at least one of the patterns appears in the window."""

    def __new__(cls, *patterns):
        if len(patterns) < 2 or not all(isinstance(pattern, str) and pattern for pattern in patterns):
            raise ValueError('AnyOf needs at least two non-empty patterns')
        for pattern in patterns:
            re.compile(pattern)
        self = super().__new__(cls, '|'.join(f'(?:{pattern})' for pattern in patterns))
        self.patterns = tuple(patterns)
        return self


def missing(expectation, window):
    """The (stable reason, printed text) of an expectation the window does not meet, or None when it is met."""
    if re.search(expectation, window):
        return None
    if isinstance(expectation, AnyOf):
        text = 'missing any of ' + ' | '.join(f'/{pattern}/' for pattern in expectation.patterns)
        return text, text
    return f'missing /{expectation}/', f'missing /{expectation}/'
