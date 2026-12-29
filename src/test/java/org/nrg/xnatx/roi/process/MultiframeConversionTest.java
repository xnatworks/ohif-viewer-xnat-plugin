package org.nrg.xnatx.roi.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import icr.etherj2.dicom.ConversionException;
import icr.etherj2.dicom.DicomToolkit;
import icr.etherj2.dicom.RoiConverter;
import icr.etherj2.dicom.iod.Contour;
import icr.etherj2.dicom.iod.ContourImage;
import icr.etherj2.dicom.iod.Iods;
import icr.etherj2.dicom.iod.RoiContour;
import icr.etherj2.dicom.iod.RtStruct;
import icr.etherj2.aim.ImageAnnotationCollection;
import icr.etherj2.aim.TwoDimensionGeometricShape;
import icr.xnat.plugin.roi.entity.DicomSpatialData;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.io.DicomOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.nrg.xnatx.plugin.PluginException;
import org.nrg.xnatx.roi.service.DicomSpatialDataService;

/**
 * ROI conversion against an Enhanced CT whose Plane Orientation and Pixel
 * Measures are in the Shared Functional Groups Sequence and whose Plane
 * Position is per frame, the usual layout. Both conversion directions are run
 * with the spatial data cache cold (files scanned) and warm (map rebuilt from
 * the cached spatial data).
 */
class MultiframeConversionTest
{
	private static final String ROOT = "1.2.826.0.1.3680043.10.1499.700";
	private static final String SERIES = ROOT+".2";
	private static final String ENH_UID = ROOT+".10";
	private static final String FOR = ROOT+".3";
	private static final int FRAMES = 3;
	private static final int SIZE = 16;

	@TempDir
	Path scanDir;

	private final List<DicomSpatialData> cache = new ArrayList<>();
	private DicomSpatialDataService service;

	@BeforeEach
	void setUp() throws IOException
	{
		write(enhancedCt(), scanDir.resolve("enhanced-ct.dcm").toFile());
		service = (DicomSpatialDataService) Proxy.newProxyInstance(
			getClass().getClassLoader(),
			new Class<?>[] {DicomSpatialDataService.class},
			(proxy, method, args) ->
			{
				switch (method.getName())
				{
					case "create":
						@SuppressWarnings("unchecked")
						List<DicomSpatialData> list = (List<DicomSpatialData>) args[0];
						cache.addAll(list);
						return null;
					case "findForSeries":
						List<DicomSpatialData> found = new ArrayList<>();
						for (DicomSpatialData dsd : cache)
						{
							if (dsd.getSeriesUid().equals(args[0]))
							{
								found.add(dsd);
							}
						}
						return found;
					default:
						throw new UnsupportedOperationException(method.getName());
				}
			});
	}

	@Test
	void rtStructToAimWithColdCache() throws Exception
	{
		ImageAnnotationCollection iac = converter().toIac(rtStruct(), coldMap());
		assertOneMarkupOnFrame2(iac);
	}

	@Test
	void aimToRtStructWithColdCache() throws Exception
	{
		Map<String,Attributes> map = coldMap();
		ImageAnnotationCollection iac = converter().toIac(rtStruct(), map);
		assertContourOnFrame2(converter().toRtStruct(iac, map));
	}

	@Test
	void rtStructToAimWithWarmCache() throws Exception
	{
		coldMap();
		assertFalse(cache.isEmpty(), "cold scan should fill the cache");
		ImageAnnotationCollection iac = converter().toIac(rtStruct(), warmMap());
		assertOneMarkupOnFrame2(iac);
	}

	@Test
	void aimToRtStructWithWarmCache() throws Exception
	{
		ImageAnnotationCollection iac = converter().toIac(rtStruct(), coldMap());
		assertContourOnFrame2(converter().toRtStruct(iac, warmMap()));
	}

	/**
	 * Guards the workaround: against the object as read from disk,
	 * etherj2-core 0.2 drops the contour when converting RTSTRUCT to AIM
	 * (it logs a warning) and fails converting AIM to RTSTRUCT. When this
	 * test fails, etherj2 falls back to the shared groups itself and
	 * mergeSharedFunctionalGroups can go.
	 */
	@Test
	void etherj2StillNeedsTheSharedGroupWorkaround() throws Exception
	{
		Attributes raw = enhancedCt();
		raw.remove(Tag.PixelData);
		Map<String,Attributes> rawMap = Collections.singletonMap(ENH_UID, raw);

		ImageAnnotationCollection dropped = converter().toIac(rtStruct(), rawMap);
		assertTrue(dropped.getAnnotationList().get(0).getMarkupList().isEmpty());

		ImageAnnotationCollection iac = converter().toIac(rtStruct(), coldMap());
		ConversionException ex = assertThrows(ConversionException.class,
			() -> converter().toRtStruct(iac, rawMap));
		assertTrue(ex.getMessage().contains("PlaneOrientationSequence"),
			ex.getMessage());
	}

	private Map<String,Attributes> coldMap() throws PluginException
	{
		Helper helper = new Helper(service);
		helper.buildFromScans(Collections.singletonMap(SERIES, scanDir.toString()));
		Map<String,Attributes> map = helper.getDicomObjectMap();
		assertEquals(Collections.singleton(ENH_UID), map.keySet());
		return map;
	}

	private Map<String,Attributes> warmMap() throws PluginException
	{
		Helper helper = new Helper(service);
		assertTrue(helper.buildFromSpatialDataService(
			Collections.singletonList(SERIES)), "cache should hit");
		return helper.getDicomObjectMap();
	}

	private static RoiConverter converter()
	{
		return DicomToolkit.getToolkit().createRoiConverter();
	}

	private static void assertOneMarkupOnFrame2(ImageAnnotationCollection iac)
	{
		assertNotNull(iac);
		assertEquals(1, iac.getAnnotationList().size());
		assertEquals(1, iac.getAnnotationList().get(0).getMarkupList().size());
		TwoDimensionGeometricShape shape = (TwoDimensionGeometricShape)
			iac.getAnnotationList().get(0).getMarkupList().get(0);
		assertEquals(2, shape.getReferencedFrameNumber());
	}

	private static void assertContourOnFrame2(RtStruct rtStruct)
	{
		List<RoiContour> roiContours =
			rtStruct.getRoiContourModule().getRoiContourList();
		assertEquals(1, roiContours.size());
		List<Contour> contours = roiContours.get(0).getContourList();
		assertEquals(1, contours.size());
		ContourImage image = contours.get(0).getContourImageList().get(0);
		assertEquals(ENH_UID, image.getReferencedSopInstanceUid());
		assertEquals(2, image.getReferencedFrameNumber());
		assertEquals(2.0, contours.get(0).getContourData().get(0).z, 1e-6);
	}

	/** Enhanced CT: orientation and pixel measures shared, position per frame. */
	static Attributes enhancedCt()
	{
		Attributes d = common(UID.EnhancedCTImageStorage, ENH_UID, "CT");
		d.setString(Tag.SeriesInstanceUID, VR.UI, SERIES);
		d.setInt(Tag.SeriesNumber, VR.IS, 1);
		d.setString(Tag.ImageType, VR.CS, "ORIGINAL", "PRIMARY", "AXIAL", "NONE");
		d.setInt(Tag.InstanceNumber, VR.IS, 1);
		d.setInt(Tag.NumberOfFrames, VR.IS, FRAMES);
		d.setInt(Tag.SamplesPerPixel, VR.US, 1);
		d.setString(Tag.PhotometricInterpretation, VR.CS, "MONOCHROME2");
		d.setInt(Tag.Rows, VR.US, SIZE);
		d.setInt(Tag.Columns, VR.US, SIZE);
		d.setInt(Tag.BitsAllocated, VR.US, 16);
		d.setInt(Tag.BitsStored, VR.US, 12);
		d.setInt(Tag.HighBit, VR.US, 11);
		d.setInt(Tag.PixelRepresentation, VR.US, 0);

		Attributes shared = new Attributes();
		Attributes orientation = new Attributes();
		orientation.setDouble(Tag.ImageOrientationPatient, VR.DS, 1, 0, 0, 0, 1, 0);
		shared.newSequence(Tag.PlaneOrientationSequence, 1).add(orientation);
		Attributes measures = new Attributes();
		measures.setDouble(Tag.PixelSpacing, VR.DS, 0.5, 0.5);
		measures.setDouble(Tag.SliceThickness, VR.DS, 2);
		shared.newSequence(Tag.PixelMeasuresSequence, 1).add(measures);
		d.newSequence(Tag.SharedFunctionalGroupsSequence, 1).add(shared);

		Sequence perFrame = d.newSequence(Tag.PerFrameFunctionalGroupsSequence, FRAMES);
		for (int i=0; i<FRAMES; i++)
		{
			Attributes frame = new Attributes();
			Attributes position = new Attributes();
			position.setDouble(Tag.ImagePositionPatient, VR.DS, -4, -4, 2.0*i);
			frame.newSequence(Tag.PlanePositionSequence, 1).add(position);
			Attributes content = new Attributes();
			content.setInt(Tag.InStackPositionNumber, VR.UL, i+1);
			frame.newSequence(Tag.FrameContentSequence, 1).add(content);
			perFrame.add(frame);
		}
		d.setBytes(Tag.PixelData, VR.OW, new byte[FRAMES*SIZE*SIZE*2]);
		return d;
	}

	/** RTSTRUCT with one closed contour (a 2 mm square) on frame 2, z = 2. */
	static RtStruct rtStruct()
	{
		Attributes d = common(UID.RTStructureSetStorage, ROOT+".20", "RTSTRUCT");
		d.setString(Tag.SeriesInstanceUID, VR.UI, ROOT+".21");
		d.setInt(Tag.SeriesNumber, VR.IS, 200);
		d.setInt(Tag.InstanceNumber, VR.IS, 1);
		d.setString(Tag.OperatorsName, VR.PN, "");
		d.setString(Tag.StructureSetLabel, VR.SH, "MF_RT");
		d.setString(Tag.StructureSetDate, VR.DA, "20261222");
		d.setString(Tag.StructureSetTime, VR.TM, "120000");

		Attributes refFor = new Attributes();
		refFor.setString(Tag.FrameOfReferenceUID, VR.UI, FOR);
		Attributes refStudy = new Attributes();
		refStudy.setString(Tag.ReferencedSOPClassUID, VR.UI, "1.2.840.10008.3.1.2.3.1");
		refStudy.setString(Tag.ReferencedSOPInstanceUID, VR.UI, ROOT+".1");
		Attributes refSeries = new Attributes();
		refSeries.setString(Tag.SeriesInstanceUID, VR.UI, SERIES);
		Sequence images = refSeries.newSequence(Tag.ContourImageSequence, FRAMES);
		for (int i=1; i<=FRAMES; i++)
		{
			images.add(frameRef(i));
		}
		refStudy.newSequence(Tag.RTReferencedSeriesSequence, 1).add(refSeries);
		refFor.newSequence(Tag.RTReferencedStudySequence, 1).add(refStudy);
		d.newSequence(Tag.ReferencedFrameOfReferenceSequence, 1).add(refFor);

		Attributes ssRoi = new Attributes();
		ssRoi.setInt(Tag.ROINumber, VR.IS, 1);
		ssRoi.setString(Tag.ReferencedFrameOfReferenceUID, VR.UI, FOR);
		ssRoi.setString(Tag.ROIName, VR.LO, "Square");
		ssRoi.setString(Tag.ROIDescription, VR.ST, "Square on frame 2");
		ssRoi.setString(Tag.ROIGenerationAlgorithm, VR.CS, "MANUAL");
		d.newSequence(Tag.StructureSetROISequence, 1).add(ssRoi);

		Attributes roiContour = new Attributes();
		roiContour.setInt(Tag.ReferencedROINumber, VR.IS, 1);
		roiContour.setInt(Tag.ROIDisplayColor, VR.IS, 255, 0, 0);
		Attributes contour = new Attributes();
		contour.newSequence(Tag.ContourImageSequence, 1).add(frameRef(2));
		contour.setString(Tag.ContourGeometricType, VR.CS, "CLOSED_PLANAR");
		contour.setInt(Tag.NumberOfContourPoints, VR.IS, 4);
		contour.setInt(Tag.ContourNumber, VR.IS, 1);
		contour.setDouble(Tag.ContourData, VR.DS,
			-1, -1, 2,  1, -1, 2,  1, 1, 2,  -1, 1, 2);
		roiContour.newSequence(Tag.ContourSequence, 1).add(contour);
		d.newSequence(Tag.ROIContourSequence, 1).add(roiContour);

		Attributes obs = new Attributes();
		obs.setInt(Tag.ObservationNumber, VR.IS, 1);
		obs.setInt(Tag.ReferencedROINumber, VR.IS, 1);
		obs.setString(Tag.RTROIInterpretedType, VR.CS, "ORGAN");
		obs.setString(Tag.ROIInterpreter, VR.PN, "");
		d.newSequence(Tag.RTROIObservationsSequence, 1).add(obs);
		return Iods.rtStruct(d);
	}

	private static Attributes frameRef(int frame)
	{
		Attributes r = new Attributes();
		r.setString(Tag.ReferencedSOPClassUID, VR.UI, UID.EnhancedCTImageStorage);
		r.setString(Tag.ReferencedSOPInstanceUID, VR.UI, ENH_UID);
		r.setInt(Tag.ReferencedFrameNumber, VR.IS, frame);
		return r;
	}

	private static Attributes common(String cuid, String iuid, String modality)
	{
		Attributes d = new Attributes();
		d.setString(Tag.SpecificCharacterSet, VR.CS, "ISO_IR 100");
		d.setString(Tag.SOPClassUID, VR.UI, cuid);
		d.setString(Tag.SOPInstanceUID, VR.UI, iuid);
		d.setString(Tag.StudyInstanceUID, VR.UI, ROOT+".1");
		d.setString(Tag.FrameOfReferenceUID, VR.UI, FOR);
		d.setString(Tag.Modality, VR.CS, modality);
		d.setString(Tag.PatientName, VR.PN, "Multiframe^Test");
		d.setString(Tag.PatientID, VR.LO, "MF");
		d.setString(Tag.PatientBirthDate, VR.DA, "19700101");
		d.setString(Tag.PatientSex, VR.CS, "O");
		d.setString(Tag.StudyDate, VR.DA, "20261222");
		d.setString(Tag.StudyTime, VR.TM, "120000");
		d.setString(Tag.StudyID, VR.SH, "1");
		d.setString(Tag.AccessionNumber, VR.SH, "");
		d.setString(Tag.ReferringPhysicianName, VR.PN, "");
		d.setString(Tag.Manufacturer, VR.LO, "Test");
		return d;
	}

	private static void write(Attributes d, File f) throws IOException
	{
		Attributes fmi = d.createFileMetaInformation(UID.ExplicitVRLittleEndian);
		try (DicomOutputStream dos = new DicomOutputStream(new FileOutputStream(f),
			UID.ExplicitVRLittleEndian))
		{
			dos.writeDataset(fmi, d);
		}
	}

	/** Exposes AbstractConversionHelper's map building; converts nothing. */
	private static class Helper extends AbstractConversionHelper
	{
		Helper(DicomSpatialDataService service) throws PluginException
		{
			super(null, "AIM", service);
		}

		@Override
		public byte[] convert()
		{
			throw new UnsupportedOperationException();
		}

		@Override
		public Set<String> outputTypes()
		{
			return Collections.emptySet();
		}
	}
}
