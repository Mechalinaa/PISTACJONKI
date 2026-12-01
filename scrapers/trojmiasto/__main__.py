"""python -m scrapers.trojmiasto --help"""
import sys

from ..core.cli import main
from .adapter import TrojmiastoAdapter

if __name__ == "__main__":
    sys.exit(main(TrojmiastoAdapter, prog="python -m scrapers.trojmiasto"))
