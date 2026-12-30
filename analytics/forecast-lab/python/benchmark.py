"""Measure finite batch workers with byte-identical inputs. Linux /proc provides summed RSS."""
import glob
import hashlib
import json
import math
import os
from pathlib import Path
import subprocess
import sys
import tempfile
from time import perf_counter, sleep

ROOT = Path(__file__).resolve().parents[1]
ENV = {**os.environ, "OPENBLAS_NUM_THREADS": "1", "OMP_NUM_THREADS": "1"}


def rss_kib(pid):
    try:
        return next(int(line.split()[1]) for line in Path(f"/proc/{pid}/status").read_text().splitlines()
                    if line.startswith("VmRSS:"))
    except (OSError, StopIteration):
        return 0


def run(command, source):
    with tempfile.TemporaryFile() as stdout, source.open("rb") as stdin:
        peak = 0
        started = perf_counter()
        with subprocess.Popen(command, stdin=stdin, stdout=stdout, stderr=subprocess.PIPE, env=ENV) as child:
            while child.poll() is None:
                peak = max(peak, rss_kib(os.getpid()) + rss_kib(child.pid))
                if perf_counter() - started > 30:
                    child.kill()
                    child.wait()
                    raise TimeoutError(f"Batch deadline exceeded: {command[0]}")
                sleep(0.005)
            if child.returncode != 0:
                raise RuntimeError(child.stderr.read().decode())
        elapsed = (perf_counter() - started) * 1000
        size = stdout.tell()
        stdout.seek(0)
        result = stdout.readline()
        timings = json.loads(stdout.readline())
        return result, {**timings, "wallMs": elapsed, "sampledParentChildRssKiB": peak, "outputBytes": size}


def parity(reference, candidate):
    maximum = 0
    assert len(reference["results"]) == len(candidate["results"])
    for left, right in zip(reference["results"], candidate["results"]):
        for key in ("weights", "predictions"):
            assert len(left[key]) == len(right[key])
            for a, b in zip(left[key], right[key]):
                assert math.isclose(a, b, abs_tol=1e-8 + 1e-8 * abs(a), rel_tol=0), (a, b)
                maximum = max(maximum, abs(a - b))
    return maximum


def main():
    files = sorted(Path(item) for item in glob.glob(sys.argv[1] + "/tier*.json"))
    assert len(files) == 12, "Expected both horizons for all six frozen seeds/tiers"
    reference = ["node", str(ROOT / "batch-reference.mjs")]
    candidate = [sys.executable, str(ROOT / "python/ridge_worker.py")]
    for source in files:
        left, js = run(reference, source)
        right, python = run(candidate, source)
        maximum = parity(json.loads(left), json.loads(right))
        repeated, _ = run(candidate, source)
        assert right == repeated, "Batched Python numerical output changed on repeat"
        with source.open("rb") as stream:
            digest = hashlib.file_digest(stream, "sha256").hexdigest()
        print(json.dumps({"case": source.stem, "inputBytes": source.stat().st_size,
                          "inputSha256": digest,
                          "maxDifference": maximum, "javascript": js, "python": python}), flush=True)
    with tempfile.TemporaryDirectory() as directory:
        invalid = Path(directory) / "invalid.json"
        invalid.write_text('{"features":[[1]],"labels":[1],"predict":[[1]],"columns":[1,2]}')
        with invalid.open("rb") as stream:
            outcome = subprocess.run(candidate, stdin=stream, capture_output=True, env=ENV, timeout=30)
        assert outcome.returncode != 0 and not outcome.stdout, "Malformed batch produced partial predictions"


if __name__ == "__main__":
    main()
