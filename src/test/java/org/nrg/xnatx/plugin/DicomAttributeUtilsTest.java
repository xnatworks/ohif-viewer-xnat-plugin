package org.nrg.xnatx.plugin;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.io.DicomInputStream;
import org.junit.jupiter.api.Test;

class DicomAttributeUtilsTest
{
	private static final int[] POS_FRAME_2 = {
		Tag.PerFrameFunctionalGroupsSequence, 2,
		Tag.PlanePositionSequence, 0,
		Tag.ImagePositionPatient};

	@Test
	void setDoublesCreatesSequencesAndPadsItems()
	{
		Attributes dcm = new Attributes();
		DicomAttributeUtils.setDoubles(dcm, POS_FRAME_2, VR.DS, 1.5, -2.0, 3.25);

		assertEquals(3, dcm.getSequence(Tag.PerFrameFunctionalGroupsSequence).size());
		assertArrayEquals(new double[] {1.5, -2.0, 3.25},
			DicomAttributeUtils.getDoubles(dcm, POS_FRAME_2));
		assertEquals(VR.DS, dcm.getNestedDataset(Tag.PerFrameFunctionalGroupsSequence, 2)
			.getNestedDataset(Tag.PlanePositionSequence).getVR(Tag.ImagePositionPatient));
	}

	@Test
	void setDoublesReusesExistingItems()
	{
		Attributes dcm = new Attributes();
		DicomAttributeUtils.setDoubles(dcm, POS_FRAME_2, VR.DS, 1, 2, 3);
		Attributes item = dcm.getNestedDataset(Tag.PerFrameFunctionalGroupsSequence, 2);
		DicomAttributeUtils.setDoubles(dcm, new int[] {
			Tag.PerFrameFunctionalGroupsSequence, 2,
			Tag.PixelMeasuresSequence, 0,
			Tag.PixelSpacing}, VR.DS, 0.5, 0.5);

		assertEquals(3, dcm.getSequence(Tag.PerFrameFunctionalGroupsSequence).size());
		assertSame(item, dcm.getNestedDataset(Tag.PerFrameFunctionalGroupsSequence, 2));
		assertArrayEquals(new double[] {1, 2, 3},
			DicomAttributeUtils.getDoubles(dcm, POS_FRAME_2));
	}

	@Test
	void getDoublesReturnsNullForMissingPath()
	{
		Attributes dcm = new Attributes();
		assertNull(DicomAttributeUtils.getDoubles(dcm, POS_FRAME_2));
		DicomAttributeUtils.setDoubles(dcm, new int[] {
			Tag.PerFrameFunctionalGroupsSequence, 0,
			Tag.PlanePositionSequence, 0,
			Tag.ImagePositionPatient}, VR.DS, 1, 2, 3);
		assertNull(DicomAttributeUtils.getDoubles(dcm, POS_FRAME_2));
	}

	@Test
	void getDoublesOnTopLevelTag()
	{
		Attributes dcm = new Attributes();
		dcm.setDouble(Tag.PixelSpacing, VR.DS, 0.7, 0.8);
		assertArrayEquals(new double[] {0.7, 0.8},
			DicomAttributeUtils.getDoubles(dcm, Tag.PixelSpacing));
	}

	@Test
	void rejectsMalformedPath()
	{
		Attributes dcm = new Attributes();
		assertThrows(IllegalArgumentException.class,
			() -> DicomAttributeUtils.getDoubles(dcm,
				Tag.PerFrameFunctionalGroupsSequence, 0));
	}

	@Test
	void getStringsFallsBackToDefault()
	{
		String[] empty = {};
		Attributes dcm = new Attributes();
		assertSame(empty, DicomAttributeUtils.getStrings(dcm, Tag.ImageType, empty));
		dcm.setNull(Tag.ImageType, VR.CS);
		assertSame(empty, DicomAttributeUtils.getStrings(dcm, Tag.ImageType, empty));
		dcm.setString(Tag.ImageType, VR.CS, "ORIGINAL", "PRIMARY", "AXIAL");
		assertArrayEquals(new String[] {"ORIGINAL", "PRIMARY", "AXIAL"},
			DicomAttributeUtils.getStrings(dcm, Tag.ImageType, empty));
	}

	@Test
	void withoutPixelDataLeavesSourceUntouched()
	{
		Attributes dcm = new Attributes();
		dcm.setString(Tag.SOPInstanceUID, VR.UI, "1.2.3");
		dcm.setBytes(Tag.PixelData, VR.OW, new byte[16]);

		Attributes copy = DicomAttributeUtils.withoutPixelData(dcm);

		assertFalse(copy.contains(Tag.PixelData));
		assertEquals("1.2.3", copy.getString(Tag.SOPInstanceUID));
		assertTrue(dcm.contains(Tag.PixelData));
	}

	@Test
	void writePart10UsesEmbeddedFileMetaInformation() throws Exception
	{
		Attributes dcm = Attributes.createFileMetaInformation("1.2.3.4",
			UID.RTStructureSetStorage, UID.ImplicitVRLittleEndian);
		dcm.setString(Tag.SOPClassUID, VR.UI, UID.RTStructureSetStorage);
		dcm.setString(Tag.SOPInstanceUID, VR.UI, "1.2.3.4");
		dcm.setString(Tag.StructureSetLabel, VR.SH, "Label");

		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		DicomAttributeUtils.writePart10(dcm, baos);
		byte[] bytes = baos.toByteArray();

		assertEquals("DICM", new String(Arrays.copyOfRange(bytes, 128, 132),
			StandardCharsets.US_ASCII));
		try (DicomInputStream dis = new DicomInputStream(new ByteArrayInputStream(bytes)))
		{
			Attributes dataset = dis.readDataset();
			Attributes fmi = dis.getFileMetaInformation();
			assertNotNull(fmi);
			assertEquals(UID.ImplicitVRLittleEndian, fmi.getString(Tag.TransferSyntaxUID));
			assertEquals("1.2.3.4", fmi.getString(Tag.MediaStorageSOPInstanceUID));
			assertEquals("Label", dataset.getString(Tag.StructureSetLabel));
			assertFalse(dataset.contains(Tag.TransferSyntaxUID));
		}
	}

	@Test
	void writePart10CreatesFileMetaInformationWhenAbsent() throws Exception
	{
		Attributes dcm = new Attributes();
		dcm.setString(Tag.SOPClassUID, VR.UI, UID.CTImageStorage);
		dcm.setString(Tag.SOPInstanceUID, VR.UI, "1.2.3.5");

		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		DicomAttributeUtils.writePart10(dcm, baos);

		try (DicomInputStream dis = new DicomInputStream(
			new ByteArrayInputStream(baos.toByteArray())))
		{
			Attributes dataset = dis.readDataset();
			Attributes fmi = dis.getFileMetaInformation();
			assertEquals(UID.ImplicitVRLittleEndian, fmi.getString(Tag.TransferSyntaxUID));
			assertEquals(UID.CTImageStorage, fmi.getString(Tag.MediaStorageSOPClassUID));
			assertEquals("1.2.3.5", dataset.getString(Tag.SOPInstanceUID));
		}
	}
}
