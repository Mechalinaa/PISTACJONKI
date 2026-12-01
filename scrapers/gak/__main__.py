"""python -m scrapers.gak --help"""
import sys

from ..core.cli import main
from .adapter import GakAdapter

if __name__ == "__main__":
    sys.exit(main(GakAdapter, prog="python -m scrapers.gak"))
