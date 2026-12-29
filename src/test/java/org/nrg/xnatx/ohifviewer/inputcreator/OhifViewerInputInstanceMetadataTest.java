package org.nrg.xnatx.ohifviewer.inputcreator;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import icr.etherj2.dicom.DicomToolkit;
import icr.etherj2.dicom.SopInstance;
import java.io.File;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.junit.jupiter.api.Test;

/**
 * Image geometry in the viewer metadata falls back to the same defaults as
 * with etherj-core 1.1.6: orientation and position 0, pixel spacing 1.
 */
class OhifViewerInputInstanceMetadataTest
{
	private static final double[] ZERO3 = {0, 0, 0};
	private static final double[] ZERO6 = {0, 0, 0, 0, 0, 0};
	private static final double[] ONE2 = {1, 1};

	@Test
	void absentGeometryUsesDefaults()
	{
		assertGeometry(metadata(ct()), ZERO6, ZERO3, ONE2);
	}

	@Test
	void emptyGeometryUsesDefaults()
	{
		Attributes dcm = ct();
		dcm.setNull(Tag.ImageOrientationPatient, VR.DS);
		dcm.setNull(Tag.ImagePositionPatient, VR.DS);
		dcm.setNull(Tag.PixelSpacing, VR.DS);
		assertGeometry(metadata(dcm), ZERO6, ZERO3, ONE2);
	}

	@Test
	void populatedGeometryIsKept()
	{
		Attributes dcm = ct();
		dcm.setDouble(Tag.ImageOrientationPatient, VR.DS, 1, 0, 0, 0, 1, 0);
		dcm.setDouble(Tag.ImagePositionPatient, VR.DS, -10, -20, 4.5);
		dcm.setDouble(Tag.PixelSpacing, VR.DS, 0.7, 0.8);
		assertGeometry(metadata(dcm), new double[] {1, 0, 0, 0, 1, 0},
			new double[] {-10, -20, 4.5}, new double[] {0.7, 0.8});
	}

	@Test
	void malformedOrWrongLengthGeometryUsesDefaults()
	{
		Attributes dcm = ct();
		dcm.setString(Tag.ImageOrientationPatient, VR.DS, "abc", "1", "0", "0", "1", "0");
		dcm.setDouble(Tag.ImagePositionPatient, VR.DS, 1, 2);
		dcm.setDouble(Tag.PixelSpacing, VR.DS, 0, 0);
		assertGeometry(metadata(dcm), ZERO6, ZERO3, ONE2);
	}

	private static void assertGeometry(OhifViewerInputInstanceMetadata md,
		double[] orientation, double[] position, double[] spacing)
	{
		assertArrayEquals(orientation, md.getImageOrientationPatient(), 0.0);
		assertArrayEquals(position, md.getImagePositionPatient(), 0.0);
		assertArrayEquals(spacing, md.getPixelSpacing(), 0.0);
	}

	private static OhifViewerInputInstanceMetadata metadata(Attributes dcm)
	{
		SopInstance sop = DicomToolkit.getToolkit().createSopInstance(
			new File("unused.dcm"), dcm);
		return new OhifViewerInputInstanceMetadata(sop);
	}

	private static Attributes ct()
	{
		Attributes dcm = new Attributes();
		dcm.setString(Tag.SOPClassUID, VR.UI, UID.CTImageStorage);
		dcm.setString(Tag.SOPInstanceUID, VR.UI, "1.2.826.0.1.3680043.10.1499.701.1");
		dcm.setString(Tag.SeriesInstanceUID, VR.UI, "1.2.826.0.1.3680043.10.1499.701.2");
		dcm.setString(Tag.StudyInstanceUID, VR.UI, "1.2.826.0.1.3680043.10.1499.701.3");
		dcm.setString(Tag.Modality, VR.CS, "CT");
		dcm.setInt(Tag.Rows, VR.US, 4);
		dcm.setInt(Tag.Columns, VR.US, 4);
		return dcm;
	}
}
