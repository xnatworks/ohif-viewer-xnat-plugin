/*********************************************************************
 * Copyright (c) 2018, Institute of Cancer Research
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions
 * are met:
 *
 * (1) Redistributions of source code must retain the above copyright
 *     notice, this list of conditions and the following disclaimer.
 *
 * (2) Redistributions in binary form must reproduce the above
 *     copyright notice, this list of conditions and the following
 *     disclaimer in the documentation and/or other materials provided
 *     with the distribution.
 *
 * (3) Neither the name of the Institute of Cancer Research nor the
 *     names of its contributors may be used to endorse or promote
 *     products derived from this software without specific prior
 *     written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
 * "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT
 * LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS
 * FOR A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE
 * COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT,
 * INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES
 * (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR
 * SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION)
 * HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT,
 * STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
 * ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED
 * OF THE POSSIBILITY OF SUCH DAMAGE.
 *********************************************************************/
package org.nrg.xnatx.roi.process;

import com.google.common.collect.ImmutableMap;
import icr.etherj2.PathScan;
import icr.etherj2.PathScanContext;
import icr.etherj2.StringUtils;
import icr.etherj2.dicom.DicomToolkit;
import icr.etherj2.dicom.DicomUtils;
import org.nrg.xnatx.plugin.PluginCode;
import org.nrg.xnatx.plugin.PluginException;
import org.nrg.xnatx.roi.Constants;
import org.nrg.xnatx.plugin.PluginUtils;
import icr.xnat.plugin.roi.entity.DicomSpatialData;
import org.nrg.xnatx.roi.data.RoiCollection;
import org.nrg.xnatx.roi.service.DicomSpatialDataService;
import java.io.File;
import java.nio.file.Path;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Attributes;
import org.nrg.xnatx.plugin.DicomAttributeUtils;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.VR;
import org.nrg.xdat.model.XnatImagescandataI;
import org.nrg.xdat.om.IcrRoicollectiondata;
import org.nrg.xdat.om.IcrRoicollectiondataSeriesuid;
import org.nrg.xdat.om.XnatImagesessiondata;
import org.nrg.xnatx.roi.RoiUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 *
 * @author jamesd
 */
public abstract class AbstractConversionHelper
	implements CollectionConverter.Helper
{
	private final static Logger logger = LoggerFactory.getLogger(
		AbstractConversionHelper.class);

	private final static Map<String,String> targetTypeDescs = new HashMap<>();
	private final static Map<String,String> targetTypeFormats = new HashMap<>();

	private Map<String,Attributes> dcmMap = null;
	protected final RoiCollection roiCollection;
	protected final DicomSpatialDataService spatialDataService;
	protected final String targetType;

	static
	{
		targetTypeDescs.put(Constants.RtStruct, "RT Structure Set");
		targetTypeDescs.put(Constants.AIM, "AIM Instance File");
		targetTypeFormats.put(Constants.RtStruct, "DICOM");
		targetTypeFormats.put(Constants.AIM, "XML");
	}

	/**
	 *
	 * @param roiCollection
	 * @param targetType
	 * @param spatialDataService
	 * @throws org.nrg.xnatx.plugin.PluginException
	 */
	public AbstractConversionHelper(RoiCollection roiCollection,
		String targetType, DicomSpatialDataService spatialDataService)
		throws PluginException
	{
		this.roiCollection = roiCollection;
		this.targetType = targetType;
		this.spatialDataService = spatialDataService;
	}

	@Override
	public File getCollectionFile()
	{
		return null;
	}

	@Override
	public Map<String,Attributes> getDicomObjectMap() throws PluginException
	{
		if (dcmMap == null)
		{
			buildDcmMap();
		}
		return ImmutableMap.copyOf(dcmMap);
	}

	@Override
	public String getTargetFileFormat()
	{
		return targetTypeFormats.getOrDefault(targetType, "Unknown");
	}

	@Override
	public String getTargetType()
	{
		return targetType;
	}

	@Override
	public String getTargetTypeDescription()
	{
		return targetTypeDescs.getOrDefault(targetType, "Unknown");
	}

	private void buildDcmMap() throws PluginException
	{
		IcrRoicollectiondata collectData = RoiUtils.getCollectionDataById(
			roiCollection.getId());
		logger.debug("Building Attributes map for ROI collection "+
			collectData.getLabel());
		List<IcrRoicollectiondataSeriesuid> seriesUidList =
			collectData.getReferences_seriesuid();
		List<String> seriesUids = new ArrayList<>();
		for (IcrRoicollectiondataSeriesuid collDataSeriesUid : seriesUidList)
		{
			seriesUids.add(collDataSeriesUid.getSeriesuid());
		}
		if (buildFromSpatialDataService(seriesUids))
		{
			return;
		}
		XnatImagesessiondata sessionData = collectData.getImageSessionData();
		Map<String,String> scanPaths = new LinkedHashMap<>();
		for (String seriesUid : seriesUids)
		{
			if ((seriesUid == null) || seriesUid.isEmpty())
			{
				logger.warn("Referenced series UIDs null or empty");
				continue;
			}
			String scanId = getScanId(sessionData, seriesUid);
			String scanPath = PluginUtils.getScanPath(sessionData, sessionData.getScanById(scanId));
			logger.debug("Scan path: {}", scanPath);
			scanPaths.put(seriesUid, scanPath);
		}
		buildFromScans(scanPaths);
		logger.debug(String.format("%d items found for ROI collection %s",
			dcmMap.size(), collectData.getLabel()));
	}

	/**
	 * Builds the map by scanning each series' files (spatial data cache miss),
	 * then stores the spatial data so later conversions can use the cache.
	 *
	 * @param scanPaths scan directory keyed by series instance UID
	 */
	void buildFromScans(Map<String,String> scanPaths) throws PluginException
	{
		dcmMap = new HashMap<>();
		for (Map.Entry<String,String> entry : scanPaths.entrySet())
		{
			String seriesUid = entry.getKey();
			String scanPath = entry.getValue();
			Map<String,Attributes> dicomObjectMap = new HashMap<>();
			DicomReceiver dcmRx = new DicomReceiver(seriesUid, dicomObjectMap);
			PathScan<Attributes> scanner = DicomToolkit.getToolkit().createPathScan();
			scanner.addContext(dcmRx);
			try
			{
				scanner.scan(scanPath);
			}
			catch (IOException ex)
			{
				throw new PluginException(ex.getMessage(), PluginCode.IO, ex);
			}
			if (dicomObjectMap.isEmpty())
			{
				throw new PluginException(
					"No DICOM files found for series UID "+seriesUid+" in path: "+scanPath,
					PluginCode.FileNotFound);
			}
			logger.debug(String.format("%d items found for series UID %s",
				dicomObjectMap.size(), seriesUid));
			dcmMap.putAll(dicomObjectMap);
		}
		saveToSpatialDataService();
	}

	/**
	 * Builds the map from the spatial data cache.
	 *
	 * @param seriesUids the referenced series instance UIDs
	 * @return false if the cache holds nothing for these series
	 */
	boolean buildFromSpatialDataService(List<String> seriesUids)
	{
		List<DicomSpatialData> dsdList = new ArrayList<>();
		for (String seriesUid : seriesUids)
		{
			List<DicomSpatialData> found =
				spatialDataService.findForSeries(seriesUid);
			if (found != null)
			{
				dsdList.addAll(found);
			}
		}
		if (dsdList.isEmpty())
		{
			return false;
		}

		dsdList.sort(new DsdComparator());
		dcmMap = new HashMap<>();
		for (DicomSpatialData dsd : dsdList)
		{
			createSpatialDicom(dsd);
		}

		logger.info("DICOM spatial data fetched from service");
		return true;
	}

	private DicomSpatialData createDicomSpatialData(Attributes dcm)
	{
		DicomSpatialData dsd = new DicomSpatialData();
	
		dsd.setSopClassUid(dcm.getString(Tag.SOPClassUID, ""));
		dsd.setSopInstanceUid(dcm.getString(Tag.SOPInstanceUID, ""));
		dsd.setFrameOfReferenceUid(dcm.getString(Tag.FrameOfReferenceUID, ""));
		dsd.setStudyUid(dcm.getString(Tag.StudyInstanceUID, ""));
		dsd.setSeriesUid(dcm.getString(Tag.SeriesInstanceUID, ""));
		String[] empty = new String[] {};
		String[] array = DicomAttributeUtils.getStrings(dcm, Tag.ImagePositionPatient, empty);
		dsd.setImagePositionPatient(String.join("\\", array));
		array = DicomAttributeUtils.getStrings(dcm, Tag.ImageOrientationPatient, empty);
		dsd.setImageOrientationPatient(String.join("\\", array));
		array = DicomAttributeUtils.getStrings(dcm, Tag.PixelSpacing, empty);
		dsd.setPixelSpacing(String.join("\\", array));
	
		return dsd;
	}

	private List<DicomSpatialData> createMultiframeDicomSpatialData(
		Attributes dcm)
	{
		List<DicomSpatialData> dsdList = new ArrayList<>();
		String sopClassUid = dcm.getString(Tag.SOPClassUID, "");
		String sopInstUid = dcm.getString(Tag.SOPInstanceUID, "");
		String forUid = dcm.getString(Tag.FrameOfReferenceUID, "");
		String studyUid = dcm.getString(Tag.StudyInstanceUID, "");
		String seriesUid = dcm.getString(Tag.SeriesInstanceUID, "");
		int nFrames = dcm.getInt(Tag.NumberOfFrames, 0);
		for (int i=0; i<nFrames; i++)
		{
			DicomSpatialData dsd = new DicomSpatialData();
			int frame = i+1;
			dsd.setSopClassUid(sopClassUid);
			dsd.setSopInstanceUid(sopInstUid);
			dsd.setFrameOfReferenceUid(forUid);
			dsd.setStudyUid(studyUid);
			dsd.setSeriesUid(seriesUid);
			dsd.setFrameNumber(frame);
			dsd.setImagePositionPatient(getImagePositionPatient(dcm, frame));
			dsd.setImageOrientationPatient(getImageOrientationPatient(dcm, frame));
			dsd.setPixelSpacing(getPixelSpacing(dcm, frame));

			dsdList.add(dsd);
		}

		return dsdList;
	}

	private Attributes createMultiframeSpatialDicom(DicomSpatialData dsd)
	{
		Attributes dcm = new Attributes();
		dcm.setString(Tag.SOPClassUID, VR.UI, dsd.getSopClassUid());
		dcm.setString(Tag.SOPInstanceUID, VR.UI, dsd.getSopInstanceUid());
		dcm.setString(Tag.FrameOfReferenceUID, VR.UI,
			dsd.getFrameOfReferenceUid());
		dcm.setString(Tag.StudyInstanceUID, VR.UI, dsd.getStudyUid());
		dcm.setString(Tag.SeriesInstanceUID, VR.UI, dsd.getSeriesUid());
		// Create the per-frame sequence, filled in later:
		// populateMultiframeSpatialDicom()
		dcm.newSequence(Tag.PerFrameFunctionalGroupsSequence, 0);

		dcmMap.put(dcm.getString(Tag.SOPInstanceUID), dcm);

		return dcm;
	}

	private void createSpatialDicom(DicomSpatialData dsd)
	{
		String sopInstUid = dsd.getSopInstanceUid();
		String sopClassUid = dsd.getSopClassUid();
		if (DicomUtils.isMultiframeImageSopClass(sopClassUid))
		{
			Attributes dcm = dcmMap.get(sopInstUid);
			if (dcm == null)
			{
				dcm = createMultiframeSpatialDicom(dsd);
			}
			populateMultiframeSpatialDicom(dcm, dsd);
			return;
		}

		Attributes dcm =  new Attributes();
		dcm.setString(Tag.SOPClassUID, VR.UI, dsd.getSopClassUid());
		dcm.setString(Tag.SOPInstanceUID, VR.UI, dsd.getSopInstanceUid());
		dcm.setString(Tag.FrameOfReferenceUID, VR.UI,
			dsd.getFrameOfReferenceUid());
		dcm.setString(Tag.StudyInstanceUID, VR.UI, dsd.getStudyUid());
		dcm.setString(Tag.SeriesInstanceUID, VR.UI, dsd.getSeriesUid());
		dcm.setDouble(Tag.ImagePositionPatient, VR.DS,
			dsd.fetchImagePositionPatientAsDoubles());
		dcm.setDouble(Tag.ImageOrientationPatient, VR.DS,
			dsd.fetchImageOrientationPatientAsDoubles());
		dcm.setDouble(Tag.PixelSpacing, VR.DS, dsd.fetchPixelSpacingAsDoubles());

		dcmMap.put(dcm.getString(Tag.SOPInstanceUID), dcm);
	}

	private double[] getImageOrientationPatient(Attributes dcm, int frame)
	{
		double[] ori = DicomAttributeUtils.getDoubles(dcm, new int[] {
			Tag.PerFrameFunctionalGroupsSequence, frame-1,
			Tag.PlaneOrientationSequence, 0,
			Tag.ImageOrientationPatient});
		if ((ori == null) || (ori.length != 6))
		{
			ori = DicomAttributeUtils.getDoubles(dcm, new int[] {
				Tag.SharedFunctionalGroupsSequence, 0,
				Tag.PlaneOrientationSequence, 0,
				Tag.ImageOrientationPatient});
		}
		if ((ori == null) || (ori.length != 6))
		{
			String serUid = dcm.getString(Tag.SeriesInstanceUID);
			String extra = (serUid != null)
				? " - Series "+serUid+", Frame "+frame
				: "";
			logger.warn("ImageOrientationPatient missing or invalid"+extra);
			ori = new double[] {};
		}
		return ori;
	}

	private double[] getImagePositionPatient(Attributes dcm, int frame)
	{
		double[] pos = DicomAttributeUtils.getDoubles(dcm, new int[] {
			Tag.PerFrameFunctionalGroupsSequence, frame-1,
			Tag.PlanePositionSequence, 0,
			Tag.ImagePositionPatient});
		if ((pos == null) || (pos.length != 3))
		{
			String serUid = dcm.getString(Tag.SeriesInstanceUID);
			String extra = (serUid != null) ? " - Series "+serUid+", Frame "+frame : "";
			logger.warn("ImagePositionPatient missing or invalid"+extra);
			pos = new double[] {};
		}
		return pos;
	}

	private double[] getPixelSpacing(Attributes dcm, int frame)
	{
		double[] spacing = DicomAttributeUtils.getDoubles(dcm, new int[] {
			Tag.PerFrameFunctionalGroupsSequence, frame-1,
			Tag.PixelMeasuresSequence, 0,
			Tag.PixelSpacing});
		if ((spacing == null) || (spacing.length != 2))
		{
			spacing = DicomAttributeUtils.getDoubles(dcm, new int[] {
				Tag.SharedFunctionalGroupsSequence, 0,
				Tag.PixelMeasuresSequence, 0,
				Tag.PixelSpacing});
		}
		if ((spacing == null) || (spacing.length != 2))
		{
			String serUid = dcm.getString(Tag.SeriesInstanceUID);
			String extra = (serUid != null) ? " - Series "+serUid+", Frame "+frame : "";
			logger.warn("PixelSpacing missing or invalid"+extra);
			spacing = new double[] {};
		}
		return spacing;
	}

	private String getScanId(XnatImagesessiondata sessionData, String refSeriesUid)
		throws PluginException
	{
		logger.debug("Finding scan ID for series UID: {}", refSeriesUid);
		for (XnatImagescandataI scan : sessionData.getScans_scan())
		{
			String seriesUid = scan.getUid();
			if ((seriesUid != null) && seriesUid.equals(refSeriesUid))
			{
				String id = scan.getId();
				logger.debug("Scan ID: {}", id);
				return id;
			}
		}
		throw new PluginException("No scan found for series UID: "+refSeriesUid,
			PluginCode.HttpNotFound);
	}

	private void populateMultiframeSpatialDicom(Attributes dcm,
		DicomSpatialData dsd)
	{
		int frame = dsd.getFrameNumber()-1;
		DicomAttributeUtils.setDoubles(dcm, new int[] {Tag.PerFrameFunctionalGroupsSequence, frame,
			Tag.PlanePositionSequence, 0, Tag.ImagePositionPatient}, VR.DS,
			dsd.fetchImagePositionPatientAsDoubles());
		DicomAttributeUtils.setDoubles(dcm, new int[] {Tag.PerFrameFunctionalGroupsSequence, frame,
			Tag.PlaneOrientationSequence, 0, Tag.ImageOrientationPatient}, VR.DS,
			dsd.fetchImageOrientationPatientAsDoubles());
		DicomAttributeUtils.setDoubles(dcm, new int[] {Tag.PerFrameFunctionalGroupsSequence, frame,
			Tag.PixelMeasuresSequence, 0, Tag.PixelSpacing}, VR.DS,
			dsd.fetchPixelSpacingAsDoubles());
	}

	private void saveToSpatialDataService()
	{
		if (dcmMap.isEmpty())
		{
			logger.warn("No DICOM spatial data to store");
			return;
		}
		List<DicomSpatialData> dsdList = new ArrayList<>();
		for (Attributes dcm : dcmMap.values())
		{
			if (DicomUtils.isMultiframeImageSopClass(dcm.getString(Tag.SOPClassUID)))
			{
				dsdList.addAll(createMultiframeDicomSpatialData(dcm));
			}
			else
			{
				dsdList.add(createDicomSpatialData(dcm));
			}
		}
		spatialDataService.create(dsdList);
		logger.info("DICOM spatial data saved to service");
	}

	private class DsdComparator implements Comparator<DicomSpatialData>
	{
		@Override
		public int compare(DicomSpatialData a, DicomSpatialData b)
		{
			if (a == null)
			{
				return (b == null) ? 0 : -1;
			}
			if (b == null)
			{
				return 1;
			}
			if (a == b)
			{
				return 0;
			}
			int value = a.getSopInstanceUid().compareTo(b.getSopInstanceUid());
			if (value != 0)
			{
				return value;
			}
			return (int) Math.signum(a.getFrameNumber()-b.getFrameNumber());
		}
	}

	private class DicomReceiver implements PathScanContext<Attributes>
	{
		private final Map<String,Attributes> dcmMap;
		private final String seriesUid;

		public DicomReceiver(String seriesUid, Map<String,Attributes> dcmMap)
		{
			this.seriesUid = seriesUid;
			this.dcmMap = dcmMap;
		}

		@Override
		public void notifyItemFound(Path path, Attributes dcm)
		{
			String uid = dcm.getString(Tag.SeriesInstanceUID);
			if (seriesUid.equals(uid) && DicomAttributeUtils.isScannable(dcm))
			{
				// Exclude pixel data to save RAM
				Attributes copy = DicomAttributeUtils.withoutPixelData(dcm);
				// etherj2-core 0.2 reads a functional group only from the
				// per-frame item when there is one, so give every per-frame
				// item the shared macros it lacks.
				DicomAttributeUtils.mergeSharedFunctionalGroups(copy);
				dcmMap.put(dcm.getString(Tag.SOPInstanceUID), copy);
			}
		}

		@Override
		public void notifyScanFinish()
		{}

		@Override
		public void notifyScanStart()
		{}
	}
}
