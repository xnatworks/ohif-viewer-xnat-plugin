package org.nrg.xnatx.roi.nifti;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import org.junit.jupiter.api.Test;
import org.nrg.xnatx.roi.data.NiftiRoiCollection;

/**
 * Reads a gzipped NIfTI-1 file written by nibabel (see
 * nifti/make_fixture.py), so that the vendored reader is checked against an
 * independent writer, on the header-only path uploads use.
 */
class NiftiFixtureTest
{
	private static final String FIXTURE = "/nifti/header-fixture.nii.gz";

	@Test
	void readsTheHeaderOfAGzippedFile() throws IOException
	{
		NiftiHeader header = NiftiToolkit.getToolkit().createReader()
			.read(new ByteArrayInputStream(fixture()), true).getHeader();

		assertEquals(NiftiHeader.Length_v1_1, header.getLength());
		assertEquals(NiftiHeader.Magic_v1_1, header.getMagic());
		assertArrayEquals(new long[] {3, 5, 4, 3, 1, 1, 1, 1}, header.getDimensions());
		assertEquals(Nifti.Int16, header.getDataType());
		assertEquals(16, header.getBitsPerPixel());
		assertArrayEquals(new double[] {1, 0.5, 0.75, 2, 1, 1, 1, 1},
			header.getPixelSpacing(), 1e-6);
		assertEquals(352f, header.getVoxelOffset());
		assertEquals(1, header.getQFormCode());
		assertEquals(2, header.getSFormCode());
		assertArrayEquals(new double[] {0.5, 0, 0, -10}, header.getAffineX(), 1e-6);
		assertArrayEquals(new double[] {0, 0.75, 0, 20}, header.getAffineY(), 1e-6);
		assertArrayEquals(new double[] {0, 0, 2, -30}, header.getAffineZ(), 1e-6);
		assertEquals(10, header.getXyztUnits());
		assertEquals("ohif fixture", header.getDescription().trim());
	}

	@Test
	void readsTheVoxelsOfAGzippedFile() throws IOException
	{
		Nifti nifti = NiftiToolkit.getToolkit().createReader()
			.read(new ByteArrayInputStream(fixture()), false);
		short[] data = nifti.getShortData();
		assertNotNull(data);
		assertEquals(60, data.length);
		for (int i=0; i<data.length; i++)
		{
			// nibabel wrote 0..59 in Fortran (NIfTI) order
			assertEquals(i, data[i]);
		}
	}

	@Test
	void uploadUsesTheHeaderDescriptionAsName() throws Exception
	{
		assertEquals("ohif fixture",
			new NiftiRoiCollection("fixture", fixture()).getName());
	}

	private static byte[] fixture() throws IOException
	{
		try (InputStream is = NiftiFixtureTest.class.getResourceAsStream(FIXTURE))
		{
			assertNotNull(is, FIXTURE);
			return is.readAllBytes();
		}
	}
}
