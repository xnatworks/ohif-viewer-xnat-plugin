package org.nrg.xnatx.roi.nifti;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import org.junit.jupiter.api.Test;

class NiftiRoundTripTest
{
	@Test
	void writesAndReadsBackALabelVolume() throws Exception
	{
		NiftiToolkit toolkit = NiftiToolkit.getToolkit();
		NiftiHeader header = toolkit.createNiftiHeader();
		header.setLength(NiftiHeader.Length_v1_1);
		header.setVoxelOffset(352);
		header.setMagic(NiftiHeader.Magic_v1_1);
		header.setDimensions(new long[] {3, 4, 3, 2, 1, 1, 1, 1});
		header.setPixelSpacing(new double[] {1, 0.5, 0.5, 2, 1, 1, 1, 1});
		header.setDataType(Nifti.Uint16);
		header.setXyztUnits(Nifti.UnitsMillimeters);
		header.setDescription("Round trip");
		Nifti nifti = toolkit.createNifti(header);
		short[] data = new short[4*3*2];
		for (int i=0; i<data.length; i++)
		{
			data[i] = (short) (i % 3);
		}
		nifti.setShortData(data);

		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		toolkit.createWriter().write(nifti, baos);
		Nifti read = toolkit.createReader().read(
			new ByteArrayInputStream(baos.toByteArray()));

		NiftiHeader readHeader = read.getHeader();
		assertArrayEquals(header.getDimensions(), readHeader.getDimensions());
		assertArrayEquals(header.getPixelSpacing(), readHeader.getPixelSpacing(), 1e-6);
		assertEquals(Nifti.Uint16, readHeader.getDataType());
		assertEquals("Round trip", readHeader.getDescription());
		assertArrayEquals(data, read.getShortData());
	}
}
