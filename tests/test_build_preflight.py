"""Fixture-only preflight: no Android tools, signing, or user bill data."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

class Preflight(unittest.TestCase):
    def setUp(self):
        t=tempfile.TemporaryDirectory()
        self.addCleanup(t.cleanup)
        self.root=Path(t.name)
        shutil.copy2(Path(__file__).resolve().parents[1]/'build.sh',self.root/'build.sh')
        self.sdk=self.root/'SDK with spaces'
        self.env=dict(os.environ,ANDROID_HOME=str(self.sdk),ANDROID_SDK_ROOT='/unused')
        self.marker=self.root/'build'/'preserve'
        self.marker.parent.mkdir()
        self.marker.write_text('keep')

    def call(self,*args):
        return subprocess.run(['bash','build.sh',*args],cwd=self.root,env=self.env,text=True,capture_output=True)

    def test_missing_inputs_leave_previous_build_untouched(self):
        run=self.call()
        self.assertNotEqual(run.returncode,0)
        self.assertIn('Missing SDK build tool',run.stderr)
        self.assertEqual(self.marker.read_text(),'keep')

    def test_check_only_finds_sdk_with_spaces_without_running_tools(self):
        b=self.root/'bin';b.mkdir()
        self.env['PATH']=str(b)+os.pathsep+self.env['PATH']
        bt=self.sdk/'build-tools/34.0.0'
        bt.mkdir(parents=True)
        for x in [*(b/x for x in ('javac','keytool','zip','python3')),*(bt/x for x in ('aapt2','d8','zipalign','apksigner'))]:
            x.write_text('#!/bin/sh\nexit 99\n');x.chmod(0o755)
        for x in [self.sdk/'platforms/android-34/android.jar',self.root/'third_party/onnxruntime/classes.jar',*(self.root/'third_party/onnxruntime/jni/arm64-v8a'/n for n in ('libonnxruntime.so','libonnxruntime4j_jni.so')),*(self.root/'app/src/main/assets/ocr'/n for n in ('ch_PP-OCRv4_det_infer.onnx','ch_PP-OCRv4_rec_infer.onnx','ppocr_keys_v1.txt'))]:
            x.parent.mkdir(parents=True,exist_ok=True);x.write_text('fixture')
        run=self.call('--check')
        self.assertEqual(run.returncode,0,run.stderr)
        self.assertIn('APK not built',run.stdout)
        self.assertTrue(self.marker.exists())
        self.assertFalse((self.root/'debug.keystore').exists())
if __name__=='__main__':
    unittest.main()
