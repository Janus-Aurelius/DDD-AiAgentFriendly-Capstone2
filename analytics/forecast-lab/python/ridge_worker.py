"""Fit and predict only. Feature selection, scope and artifact ownership stay with the caller."""
import json
import resource
import sys
from time import perf_counter

IMPORTED_AT = perf_counter()
import numpy as np
IMPORT_MS = (perf_counter() - IMPORTED_AT) * 1000


def fit_predict(features, labels, prediction_rows):
    x = np.asarray(features, dtype=np.float64)
    y = np.asarray(labels, dtype=np.float64)
    predict = np.asarray(prediction_rows, dtype=np.float64)
    if x.ndim != 2 or not x.size or y.shape != (len(x),):
        raise ValueError("Expected a nonempty feature matrix and matching labels")
    if not predict.size:
        predict = predict.reshape(0, x.shape[1])
    if predict.ndim != 2 or predict.shape[1] != x.shape[1]:
        raise ValueError("Prediction columns must match training columns")
    if not all(np.isfinite(array).all() for array in (x, y, predict)):
        raise ValueError("Numerical inputs must be finite")

    # Minimize ||Xw-y||² + ||w||² directly. The supplied constant column is penalized.
    # No second intercept is fitted. Solving the augmented problem avoids normal equations.
    width = x.shape[1]
    augmented = np.concatenate((x, np.eye(width)), axis=0)
    response = np.concatenate((y, np.zeros(width)))
    weights = np.linalg.lstsq(augmented, response, rcond=None)[0]
    predictions = np.maximum(0.0, predict @ weights)
    return weights.tolist(), predictions.tolist()


def main():
    started = perf_counter()
    request = json.load(sys.stdin)
    parse_ms = (perf_counter() - started) * 1000
    started = perf_counter()
    if "columns" in request:
        x = np.asarray(request["features"], dtype=np.float64)
        predict = np.asarray(request["predict"], dtype=np.float64)
        labels = np.asarray(request["labels"], dtype=np.float64)
        columns = request["columns"]
        if x.ndim != 2 or predict.ndim != 2 or not columns or any(
                type(width) is not int or not 0 < width <= min(x.shape[1], predict.shape[1]) for width in columns):
            raise ValueError("Invalid batch feature width")
        results = []
        for width in columns:
            weights, predictions = fit_predict(x[:, :width], labels, predict[:, :width])
            results.append({"weights": weights, "predictions": predictions})
        body = {"results": results}
    else:
        weights, predictions = fit_predict(request["features"], request["labels"], request["predict"])
        body = {"weights": weights, "predictions": predictions}
    elapsed_ms = (perf_counter() - started) * 1000
    blas = np.show_config(mode="dicts")["Build Dependencies"]["blas"]
    numerical_backend = f"{blas['name']}@{blas['version']}"
    if (sys.version_info[:3] != (3, 12, 12) or np.__version__ != "2.2.6"
            or numerical_backend != "scipy-openblas@0.3.29"):
        raise RuntimeError("Unexpected shadow runtime")
    # Linux ru_maxrss is reported in KiB.
    encode_started = perf_counter()
    encoded = json.dumps(body, allow_nan=False)
    encode_ms = (perf_counter() - encode_started) * 1000
    sys.stdout.write(encoded + "\n")
    json.dump({
               "runtime": {"python": sys.version.split()[0], "numpy": np.__version__, "blas": numerical_backend},
               "computeMs": elapsed_ms, "parseMs": parse_ms, "encodeMs": encode_ms, "numpyImportMs": IMPORT_MS,
               "peakRssKiB": resource.getrusage(resource.RUSAGE_SELF).ru_maxrss},
              sys.stdout, allow_nan=False)


if __name__ == "__main__":
    main()
