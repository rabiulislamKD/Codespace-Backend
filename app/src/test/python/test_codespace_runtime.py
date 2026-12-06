import json
import os
import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[2] / "main" / "python"))
from codespace_runtime import run


class RuntimeTests(unittest.TestCase):
    def invoke(self, source, timeout=2, args=None):
        return json.loads(run(source, "<test>", os.getcwd(), json.dumps(args or []), timeout, 4000))

    def test_stdout_and_arguments(self):
        result = self.invoke("import sys\nprint('hello', sys.argv[1])", 2, ["world"])
        self.assertTrue(result["ok"])
        self.assertIn("hello", result["stdout"])

    def test_exception_is_reported(self):
        result = self.invoke("raise ValueError('broken')")
        self.assertEqual(result["exitCode"], 1)
        self.assertIn("ValueError: broken", result["stderr"])

    def test_timeout_is_cooperative(self):
        result = self.invoke("while True:\n    pass", 1)
        self.assertTrue(result["timedOut"])
        self.assertEqual(result["exitCode"], 124)

    def test_output_is_bounded(self):
        result = json.loads(run("print('x' * 12000)", "<test>", os.getcwd(), "[]", 2, 1024))
        self.assertLessEqual(len(result["stdout"]), 1100)
        self.assertIn("output truncated", result["stdout"])


    def test_script_directory_is_added_for_sibling_imports(self):
        with tempfile.TemporaryDirectory() as folder:
            helper = pathlib.Path(folder) / "helper.py"
            helper.write_text("VALUE = 'loaded'\n", encoding="utf-8")
            filename = str(pathlib.Path(folder) / "main.py")
            result = json.loads(run("import helper\nprint(helper.VALUE)", filename, folder, "[]", 2, 4000))
            self.assertTrue(result["ok"])
            self.assertIn("loaded", result["stdout"])

    def test_cwd_is_restored(self):
        before = os.getcwd()
        with tempfile.TemporaryDirectory() as folder:
            result = json.loads(run("import os\nprint(os.getcwd())", "<test>", folder, "[]", 2, 4000))
            self.assertTrue(result["ok"])
        self.assertEqual(os.getcwd(), before)


if __name__ == "__main__":
    unittest.main()
