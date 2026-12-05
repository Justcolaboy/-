import argparse
from .common import validate, load

def main():
    parser=argparse.ArgumentParser(description='W1 OCR baseline tools')
    sub=parser.add_subparsers(dest='command',required=True)
    p=sub.add_parser('run'); p.add_argument('manifest'); p.add_argument('--out',default='outputs/baseline'); p.add_argument('--heights',nargs='+',type=int,choices=[48,64],default=[48,64]); p.add_argument('--device',default='cpu'); p.add_argument('--accept-threshold',type=float,default=.9)
    p=sub.add_parser('eval'); p.add_argument('manifest'); p.add_argument('predictions'); p.add_argument('--out',required=True)
    p=sub.add_parser('validate'); p.add_argument('result')
    args=parser.parse_args()
    if args.command=='run':
        from .inference import run,PipelineError
        try:
            run(args.manifest,args.out,args.heights,args.accept_threshold,args.device)
        except PipelineError as exc:
            import sys,json
            from pathlib import Path
            from .common import save
            save(Path(args.out)/'error.json',exc.error)
            print(json.dumps(exc.error,ensure_ascii=False),file=sys.stderr)
            raise SystemExit(1)
    elif args.command=='eval':
        from .evaluate import evaluate
        print(evaluate(args.manifest,args.predictions,args.out)['overall'])
    else:
        validate(load(args.result)); print('VALID')

if __name__=='__main__':
    main()
