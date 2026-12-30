import unittest

from ridge_worker import fit_predict


class RidgeKnownAnswers(unittest.TestCase):
    def test_constant_is_penalized(self):
        # 2(w-2)^2+w^2 has its minimum at w=4/3.
        weights, predicted = fit_predict([[1], [1]], [2, 2], [[1], [-1]])
        self.assertAlmostEqual(weights[0], 4 / 3, places=12)
        self.assertAlmostEqual(predicted[0], 4 / 3, places=12)
        self.assertEqual(predicted[1], 0)

    def test_duplicate_columns_are_regularized(self):
        # A single equation with symmetry gives w1=w2=1 for y=3.
        weights, predicted = fit_predict([[1, 1]], [3], [[2, 1]])
        self.assertAlmostEqual(weights[0], 1, places=12)
        self.assertAlmostEqual(weights[1], 1, places=12)
        self.assertAlmostEqual(predicted[0], 3, places=12)

    def test_high_scale_orthogonal_system(self):
        scale = 1e6
        weights, _ = fit_predict([[scale, 0], [0, 1]], [scale, 4], [])
        self.assertAlmostEqual(weights[0], scale**2 / (scale**2 + 1), places=12)
        self.assertAlmostEqual(weights[1], 2, places=12)

    def test_dimension_mismatch(self):
        with self.assertRaises(ValueError):
            fit_predict([[1, 0]], [1], [[1]])
