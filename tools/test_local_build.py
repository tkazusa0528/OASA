"""验证构建事务在失败和并发编辑时保护原文件。

Verifies build transactions preserve original files on failure and concurrent edits.
"""
import importlib.util
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location('local_build', Path(__file__).with_name('local_build.py'))
build = importlib.util.module_from_spec(spec)
spec.loader.exec_module(build)


class AssetTransactionTests(unittest.TestCase):
    """覆盖真实的资源暂存、备份校验及失败恢复路径。

    Covers real staging, backup verification and failure restoration paths.
    """
    def setUp(self):
        temp_root = Path(__file__).resolve().parents[1]/'.tmp'
        temp_root.mkdir(exist_ok=True)
        self.temp = tempfile.TemporaryDirectory(prefix='local-build-check-', dir=temp_root)
        self.root = Path(self.temp.name)
        self.mock = patch.object(build, 'ROOT', self.root)
        self.mock.start()
        self.backup = self.root/'backups'
        self.entries = []
        self.target = self.root/'assets/rootfs.tar.xz'
        self.target.parent.mkdir()
        self.target.write_bytes(b'original rootfs')
        self.source = self.root/'new-rootfs.tar.xz'
        self.source.write_bytes(b'new matching rootfs')

    def tearDown(self):
        self.mock.stop()
        self.temp.cleanup()

    def test_full_build_failure_restores_exact_original(self):
        with self.assertRaisesRegex(RuntimeError, 'Gradle failed'):
            with build.staged_assets({self.target:self.source}, self.backup, self.entries):
                self.assertEqual(self.target.read_bytes(), self.source.read_bytes())
                raise RuntimeError('Gradle failed')
        self.assertEqual(self.target.read_bytes(), b'original rootfs')
        self.assertEqual(build.digest(self.target), self.entries[0]['sha256'])

    def test_slim_build_restores_existing_assets(self):
        with build.staged_assets({self.target:None}, self.backup, self.entries):
            self.assertFalse(self.target.exists())
        self.assertEqual(self.target.read_bytes(), b'original rootfs')

    def test_new_staged_asset_removed_after_success(self):
        target = self.root/'assets/BUILD_MANIFEST'
        with build.staged_assets({target:self.source}, self.backup, self.entries):
            self.assertTrue(target.exists())
        self.assertFalse(target.exists())

    def test_concurrent_edit_is_retained_with_original_backup(self):
        with self.assertRaisesRegex(RuntimeError, 'Concurrent asset edit retained'):
            with build.staged_assets({self.target:self.source}, self.backup, self.entries):
                self.target.write_bytes(b'user concurrent edit')
        self.assertEqual(self.target.read_bytes(), b'user concurrent edit')
        self.assertEqual(Path(self.entries[0]['backup']).read_bytes(), b'original rootfs')

    def test_second_source_failure_restores_first_asset(self):
        with self.assertRaises(FileNotFoundError):
            with build.staged_assets({self.target:self.source, self.root/'assets/other':self.root/'missing'}, self.backup, self.entries):
                self.fail('Missing source should fail before build')
        self.assertEqual(self.target.read_bytes(), b'original rootfs')

    def test_concurrent_edit_does_not_prevent_other_restoration(self):
        other = self.root/'assets/local.properties'
        other.write_bytes(b'original SDK config')
        with self.assertRaisesRegex(RuntimeError, 'Concurrent asset edit retained'):
            with build.staged_assets({self.target:self.source,other:self.source},self.backup,self.entries):
                other.write_bytes(b'user SDK edit')
        self.assertEqual(other.read_bytes(), b'user SDK edit')
        self.assertEqual(self.target.read_bytes(), b'original rootfs')

    def test_existing_backup_cannot_be_overwritten(self):
        build.backup_file(self.target,self.backup,self.entries)
        with self.assertRaisesRegex(RuntimeError, 'Backup already exists'):
            build.backup_file(self.target,self.backup,self.entries)

    def test_backup_index_exists_before_the_build_body(self):
        import json
        with build.staged_assets({self.target:self.source},self.backup,self.entries):
            index = json.loads((self.backup/'files.json').read_text(encoding='utf-8'))
            self.assertEqual(index[0]['original'], str(self.target))
            self.assertEqual(index[0]['sha256'], build.digest(Path(index[0]['backup'])))

    def test_symlink_is_rejected_without_replacement(self):
        with patch.object(Path, 'is_symlink', return_value=True):
            with self.assertRaisesRegex(RuntimeError, 'Symlink requires'):
                build.backup_file(self.target,self.backup,self.entries)
        self.assertEqual(self.target.read_bytes(), b'original rootfs')


if __name__ == '__main__':
    unittest.main(verbosity=2)
