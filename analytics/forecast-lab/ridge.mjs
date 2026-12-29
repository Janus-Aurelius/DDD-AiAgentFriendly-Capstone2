// Use the same ridge estimator and fixed penalty for both feature sets.
export function fit(samples, columns) {
    const matrix = Array.from({ length: columns }, (_, i) =>
        Array.from({ length: columns + 1 }, (_, j) => i === j ? 1 : 0));
    for (const { x, y } of samples) for (let i = 0; i < columns; i++) {
        for (let j = 0; j < columns; j++) matrix[i][j] += x[i] * x[j];
        matrix[i][columns] += x[i] * y;
    }
    for (let i = 0; i < columns; i++) {
        const pivot = matrix[i][i];
        for (let j = i; j <= columns; j++) matrix[i][j] /= pivot;
        for (let k = 0; k < columns; k++) if (k !== i) {
            const factor = matrix[k][i];
            for (let j = i; j <= columns; j++) matrix[k][j] -= factor * matrix[i][j];
        }
    }
    return matrix.map(row => row[columns]);
}
