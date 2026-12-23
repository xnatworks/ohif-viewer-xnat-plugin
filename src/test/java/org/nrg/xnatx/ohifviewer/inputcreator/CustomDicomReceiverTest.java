package org.nrg.xnatx.ohifviewer.inputcreator;

import static org.junit.jupiter.api.Assertions.assertEquals;

import icr.etherj2.PathScan;
import icr.etherj2.dicom.DicomToolkit;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.io.DicomOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Presentation states in a scan are left out of the viewer metadata, as
 * etherj-core 1.1.6's path scan did.
 */
class CustomDicomReceiverTest
{
	private static final String ROOT = "1.2.826.0.1.3680043.10.1499.702";

	@TempDir
	Path dir;

	@Test
	void presentationStatesAreNotListed() throws IOException
	{
		write(instance(UID.CTImageStorage, ROOT+".11", ROOT+".21"), "ct.dcm");
		write(instance(UID.GrayscaleSoftcopyPresentationStateStorage,
			ROOT+".12", ROOT+".22"), "gsps.dcm");
		Map<String,String> scanIds = new HashMap<>();
		scanIds.put(ROOT+".21", "1");
		scanIds.put(ROOT+".22", "2");
		CustomDicomReceiver receiver = new CustomDicomReceiver("t", "/scans", scanIds);
		PathScan<Attributes> scan = DicomToolkit.getToolkit().createPathScan();
		scan.addContext(receiver);
		scan.scan(dir.toString());

		List<OhifViewerInputStudy> studies = receiver.getOhifViewerInput().getStudies();
		assertEquals(1, studies.size());
		List<OhifViewerInputSeries> series = studies.get(0).getSeriesList();
		assertEquals(1, series.size());
		assertEquals(ROOT+".21", series.get(0).getSeriesInstanceUid());
		assertEquals(1, series.get(0).getInstances().size());
	}

	private static Attributes instance(String cuid, String iuid, String seriesUid)
	{
		Attributes d = new Attributes();
		d.setString(Tag.SOPClassUID, VR.UI, cuid);
		d.setString(Tag.SOPInstanceUID, VR.UI, iuid);
		d.setString(Tag.StudyInstanceUID, VR.UI, ROOT+".1");
		d.setString(Tag.SeriesInstanceUID, VR.UI, seriesUid);
		d.setString(Tag.Modality, VR.CS, cuid.equals(UID.CTImageStorage) ? "CT" : "PR");
		d.setString(Tag.PatientName, VR.PN, "Scan^Test");
		d.setString(Tag.PatientID, VR.LO, "SCAN");
		d.setString(Tag.StudyDate, VR.DA, "20261222");
		d.setString(Tag.StudyTime, VR.TM, "120000");
		d.setInt(Tag.SeriesNumber, VR.IS, 1);
		d.setInt(Tag.InstanceNumber, VR.IS, 1);
		d.setInt(Tag.Rows, VR.US, 4);
		d.setInt(Tag.Columns, VR.US, 4);
		return d;
	}

	private void write(Attributes d, String name) throws IOException
	{
		try (DicomOutputStream dos = new DicomOutputStream(
			new FileOutputStream(dir.resolve(name).toFile()), UID.ExplicitVRLittleEndian))
		{
			dos.writeDataset(d.createFileMetaInformation(UID.ExplicitVRLittleEndian), d);
		}
	}
}
