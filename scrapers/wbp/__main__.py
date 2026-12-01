"""python -m scrapers.wbp --help"""
import sys

from ..core.cli import main
from .adapter import WbpAdapter

if __name__ == "__main__":
    sys.exit(main(WbpAdapter, prog="python -m scrapers.wbp"))
