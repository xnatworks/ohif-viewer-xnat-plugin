"""Writes header-fixture.nii.gz for NiftiFixtureTest with nibabel, a NIfTI
implementation independent of the plugin's vendored reader and writer.

    python -m venv venv && venv/bin/pip install nibabel==5.3.2 numpy
    venv/bin/python make_fixture.py
"""
import gzip
import io

import nibabel as nib
import numpy as np

data = np.arange(5 * 4 * 3, dtype=np.int16).reshape((5, 4, 3), order="F")
affine = np.array([
    [0.5, 0.0, 0.0, -10.0],
    [0.0, 0.75, 0.0, 20.0],
    [0.0, 0.0, 2.0, -30.0],
    [0.0, 0.0, 0.0, 1.0],
])
img = nib.Nifti1Image(data, affine)
img.header["descrip"] = b"ohif fixture"
img.set_qform(affine, code=1)
img.set_sform(affine, code=2)
img.header.set_xyzt_units("mm", "sec")
raw = img.to_bytes()
# mtime=0 so the file is the same on every run
with open("header-fixture.nii.gz", "wb") as f:
    f.write(gzip.compress(raw, mtime=0))
