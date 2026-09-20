import unittest
from unittest.mock import patch

if __package__:
    from . import runner
else:
    import runner


class RunnerSpecTest(unittest.TestCase):
    def test_security_limits_and_language_command_are_server_controlled(self):
        command = runner.docker_command("test-container", "python", "print('ok')")

        self.assertIn("none", command)
        self.assertIn("--read-only", command)
        self.assertIn("--cap-drop", command)
        self.assertEqual(command[-2:], ["python", "-"])
        self.assertNotIn("print('ok')", command)

    def test_java_class_and_package_are_derived_as_identifiers(self):
        image, command = runner.java_spec("package demo; public class Main { public static void main(String[] a) {} }")

        self.assertIn("temurin", image)
        self.assertIn("java -cp /tmp demo.Main", command[-1])

    def test_unknown_language_is_rejected(self):
        with self.assertRaises(ValueError):
            runner.docker_command("test-container", "bash", "echo unsafe")


if __name__ == "__main__":
    unittest.main()
