"""Stable line layout for motion_corrections.json: one line per top-level key, model non-clip key and clip."""
import json
import re


def compact(value):
    """Zero has one spelling: the exporters that share the resource reach it with either sign."""
    return re.sub(r'(?<=[\[,:])-0\.0(?=[,\]}])', '0.0', json.dumps(value, separators=(',', ':'), ensure_ascii=False))


def dump_resource(data):
    """One line per top-level key, model non-clip key and clip, so edits to different clips merge cleanly."""
    lines = ['{']
    top = list(data.items())
    for i, (key, value) in enumerate(top):
        comma = ',' if i < len(top) - 1 else ''
        if key != 'models':
            lines.append(f' {compact(key)}:{compact(value)}{comma}')
            continue
        lines.append(' "models":{')
        models = list(value.items())
        for j, (mid, model) in enumerate(models):
            lines.append(f'  {compact(mid)}:{{')
            fields = list(model.items())
            for k, (field, field_value) in enumerate(fields):
                field_comma = ',' if k < len(fields) - 1 else ''
                if field == 'clips':
                    lines.append('   "clips":{')
                    clips = list(field_value.items())
                    for c, (clip, clip_value) in enumerate(clips):
                        clip_comma = ',' if c < len(clips) - 1 else ''
                        lines.append(f'    {compact(clip)}:{compact(clip_value)}{clip_comma}')
                    lines.append('   }' + field_comma)
                else:
                    lines.append(f'   {compact(field)}:{compact(field_value)}{field_comma}')
            lines.append('  }' + (',' if j < len(models) - 1 else ''))
        lines.append(' }' + comma)
    lines.append('}')
    return '\n'.join(lines) + '\n'
