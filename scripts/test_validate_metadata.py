import os
import sys
import types
import unittest
from unittest.mock import MagicMock

os.environ["GH_TOKEN"] = "dummy-token"
os.environ["PR_NUMBER"] = "1"

github_mock = types.ModuleType("github")
github_mock.Github = MagicMock()
sys.modules["github"] = github_mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from validate_metadata import get_metadata_files  # noqa: E402


class TestGetMetadataFiles(unittest.TestCase):
    def test_added_metadata_file(self):
        files = [
            types.SimpleNamespace(
                filename="plugin-a/modernization-metadata/metadata.json",
                status="added",
            )
        ]

        self.assertEqual(
            get_metadata_files(files),
            ["plugin-a/modernization-metadata/metadata.json"],
        )

    def test_modified_metadata_file(self):
        files = [
            types.SimpleNamespace(
                filename="plugin-a/modernization-metadata/metadata.json",
                status="modified",
            )
        ]

        self.assertEqual(
            get_metadata_files(files),
            ["plugin-a/modernization-metadata/metadata.json"],
        )

    def test_removed_metadata_file(self):
        files = [
            types.SimpleNamespace(
                filename="plugin-a/modernization-metadata/metadata.json",
                status="removed",
            )
        ]

        self.assertEqual(get_metadata_files(files), [])

    def test_non_json_file(self):
        files = [
            types.SimpleNamespace(
                filename="plugin-a/modernization-metadata/readme.txt",
                status="added",
            )
        ]

        self.assertEqual(get_metadata_files(files), [])

    def test_file_outside_metadata_directory(self):
        files = [
            types.SimpleNamespace(
                filename="plugin-a/other-directory/metadata.json",
                status="added",
            )
        ]

        self.assertEqual(get_metadata_files(files), [])

    def test_empty_file_list(self):
        self.assertEqual(get_metadata_files([]), [])


if __name__ == "__main__":
    unittest.main()
