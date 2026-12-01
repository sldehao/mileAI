import unittest
from types import SimpleNamespace
from server import validate_request, MODEL

class Tokens:
    def encode(self, text):
        return SimpleNamespace(ids=list(range(len(text) + 2)))

class RequestTests(unittest.TestCase):
    def test_batch_and_model(self):
        self.assertEqual(['退货'], validate_request({'model': MODEL, 'input': '退货', 'dimensions': 512}, Tokens()))
        for body in [
            {'model': 'other', 'input': '退货'},
            {'model': MODEL, 'input': '退货', 'dimensions': 1536},
            {'model': MODEL, 'input': []},
            {'model': MODEL, 'input': ['']},
            {'model': MODEL, 'input': ['a'] * 17},
            {'model': MODEL, 'input': 'a' * 511},
        ]:
            with self.subTest(body=body):
                with self.assertRaises(ValueError):
                    validate_request(body, Tokens())

if __name__ == '__main__':
    unittest.main()
