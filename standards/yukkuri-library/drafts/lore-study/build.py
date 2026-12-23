"""Build the lore study on top of the approved finer models, in this worktree's .local only.

build.py [--model NAME ...] writes .local/tmp/lore/<ordinary|variant>/src/main/resources/... The approved
state is the output of ../bonnet-study and is never written here."""
import argparse
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
STUDY = HERE.parent/'bonnet-study'
sys.path[:0] = [str(HERE),str(STUDY)]
ROOT = HERE.parents[3]
OUT = ROOT/'.local/tmp/lore'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--model',nargs='+')
    args = parser.parse_args()
    # author.py reads its own switches from the command line at import.
    sys.argv = sys.argv[:1]
    import author
    import variants
    import forms
    adults = author.MODELS
    approved = author.decorate

    def decorate(study,model,fits,tex,mount,prefixes,variant=None):
        finish = approved(study,model,fits,tex,mount,prefixes,variant)
        finish.update(forms.refine(study,model,fits,mount,study.form if variant else study.species))
        return finish

    author.decorate = decorate
    for kind,names,module in (('ordinary',adults,None),('variant',variants.MODELS,variants)):
        chosen = [m for m in names if not args.model or m in args.model]
        if not chosen:
            continue
        author.STAGE,author.OUT,author.MODELS = OUT/kind,OUT/(kind+'-edit'),chosen
        # A partial build keeps the fits of the models built before.
        file = OUT/kind/'src/main/resources/assets/mcyukkuri/yukkuri_presentation/placement_fit.json'
        before = json.loads(file.read_text(encoding='utf-8'))['models'] if file.exists() else {}
        if module:
            variants.STAGE,variants.OUT,variants.MODELS = author.STAGE,author.OUT,chosen
            variants.build()
        else:
            author.build()
        fits = json.loads(file.read_text(encoding='utf-8'))
        fits['models'].update({m:fit for m,fit in before.items() if m not in chosen})
        file.write_text(json.dumps(fits),encoding='utf-8')


if __name__=='__main__':
    main()
