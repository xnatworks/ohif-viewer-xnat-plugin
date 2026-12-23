/*********************************************************************
 * This file is part of the OHIF Viewer XNAT plugin and is distributed
 * under the BSD 3-clause licence in the LICENSE file at the root of
 * this repository.
 *********************************************************************/
package org.nrg.xnatx.plugin;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Sequence;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.data.VR;
import org.dcm4che3.io.DicomOutputStream;

/**
 * Helpers for dcm4che 5 {@link Attributes}, written for the move from
 * dcm4che 2 and etherj-core to dcm4che 5 and etherj2-core:
 * <ul>
 * <li>{@link #getDoubles}, {@link #setDoubles} and {@link #getStrings} stand
 * in for dcm4che 2 {@code DicomObject} methods with no direct equivalent: tag
 * paths through nested sequences, and string arrays with a default
 * value;</li>
 * <li>{@link #withoutPixelData} and {@link #writePart10} replace dcm4che 2's
 * {@code exclude} and {@code writeDicomFile};</li>
 * <li>{@link #isScannable} and {@link #mergeSharedFunctionalGroups} keep
 * behaviour that etherj-core 1.1.6 had and etherj2-core 0.2 lacks.</li>
 * </ul>
 *
 * <p>A tag path has the form {@code {seqTag, itemIndex, seqTag, itemIndex,
 * ..., tag}}: an odd number of ints, alternating sequence tags and zero-based
 * item indexes, ending in the tag of the element itself. Item indexes must
 * not be negative.</p>
 */
public final class DicomAttributeUtils
{
	private static final String PresentationStatePrefix = "1.2.840.10008.5.1.4.1.1.11";

	/**
	 * Returns the doubles at a tag path, or null if any sequence, item or the
	 * element along the path is missing.
	 */
	public static double[] getDoubles(Attributes dcm, int... tagPath)
	{
		checkPath(tagPath);
		Attributes item = dcm;
		for (int i=0; (item != null) && (i < tagPath.length-1); i+=2)
		{
			item = item.getNestedDataset(tagPath[i], tagPath[i+1]);
		}
		return (item == null) ? null : item.getDoubles(tagPath[tagPath.length-1]);
	}

	/**
	 * Sets doubles at a tag path, creating sequences and empty items along the
	 * path as needed, as dcm4che 2's {@code putDoubles(int[], VR, double[])}
	 * did.
	 */
	public static void setDoubles(Attributes dcm, int[] tagPath, VR vr,
		double... values)
	{
		checkPath(tagPath);
		Attributes item = dcm;
		for (int i=0; i < tagPath.length-1; i+=2)
		{
			int index = tagPath[i+1];
			Sequence seq = item.ensureSequence(tagPath[i], index+1);
			while (seq.size() <= index)
			{
				seq.add(new Attributes());
			}
			item = seq.get(index);
		}
		item.setDouble(tagPath[tagPath.length-1], vr, values);
	}

	/**
	 * Returns the strings of an element, or {@code defaultValue} if the element
	 * is missing or has no value.
	 */
	public static String[] getStrings(Attributes dcm, int tag,
		String[] defaultValue)
	{
		String[] values = dcm.getStrings(tag);
		return ((values == null) || (values.length == 0)) ? defaultValue : values;
	}

	/**
	 * Returns false for objects that etherj-core 1.1.6's path scan skipped and
	 * etherj2-core 0.2's does not: objects without a SOP Class UID, and
	 * presentation states (SOP classes under 1.2.840.10008.5.1.4.1.1.11).
	 * Scan contexts that used etherj-core call this to keep the old results.
	 */
	public static boolean isScannable(Attributes dcm)
	{
		String sopClassUid = dcm.getString(Tag.SOPClassUID);
		return (sopClassUid != null) && !sopClassUid.startsWith(PresentationStatePrefix);
	}

	/**
	 * Returns a copy of the attributes without Pixel Data.
	 */
	public static Attributes withoutPixelData(Attributes dcm)
	{
		Attributes copy = new Attributes(dcm.size());
		copy.addNotSelected(dcm, Tag.PixelData);
		return copy;
	}

	/**
	 * Copies each functional group macro of a multi-frame object's Shared
	 * Functional Groups Sequence into every item of its Per-Frame Functional
	 * Groups Sequence that lacks that macro. A macro is either shared or per
	 * frame, so this changes no value: it only makes every per-frame item
	 * complete. etherj2-core 0.2's {@code DicomUtils.getFunctionGroup} reads a
	 * macro from the per-frame item whenever one exists and never falls back to
	 * the shared group, so without this, typical Enhanced MR and CT objects
	 * (orientation and pixel measures shared, position per frame) fail ROI
	 * conversion.
	 *
	 * <p>Only standard (even group) sequence elements of the shared item are
	 * copied, and an element already present in a per-frame item is left
	 * alone.</p>
	 *
	 * @param dcm a multi-frame object; modified in place
	 * @return true if any per-frame item was changed
	 */
	public static boolean mergeSharedFunctionalGroups(Attributes dcm)
	{
		Attributes shared = dcm.getNestedDataset(Tag.SharedFunctionalGroupsSequence);
		Sequence perFrame = dcm.getSequence(Tag.PerFrameFunctionalGroupsSequence);
		if ((shared == null) || (perFrame == null) || perFrame.isEmpty())
		{
			return false;
		}
		int[] macroTags = Arrays.stream(shared.tags())
			.filter(tag -> ((tag >>> 16) & 1) == 0)
			.filter(tag -> shared.getVR(tag) == VR.SQ)
			.toArray();
		boolean changed = false;
		for (Attributes frame : perFrame)
		{
			for (int tag : macroTags)
			{
				if (!frame.contains(tag))
				{
					frame.addSelected(shared, tag);
					changed = true;
				}
			}
		}
		return changed;
	}

	/**
	 * Writes the attributes as a DICOM Part 10 file (preamble, "DICM", file
	 * meta information, data set), as dcm4che 2's
	 * {@code DicomOutputStream.writeDicomFile()} did. The data set is written
	 * in the Transfer Syntax UID found in {@code dcm}, or in Implicit VR Little
	 * Endian if there is none. The file meta information is created for the
	 * data set, and any other file meta information elements (group 0002) in
	 * {@code dcm} replace the created ones, except the group length, which is
	 * always computed.
	 */
	public static void writePart10(Attributes dcm, OutputStream stream)
		throws IOException
	{
		int[] fmiTags = Arrays.stream(dcm.tags())
			.filter(tag -> (tag >>> 16) == 0x0002)
			.toArray();
		Attributes dataset = new Attributes(dcm.size());
		dataset.addNotSelected(dcm, fmiTags);
		String tsuid = dcm.getString(Tag.TransferSyntaxUID);
		if ((tsuid == null) || tsuid.isEmpty())
		{
			tsuid = UID.ImplicitVRLittleEndian;
		}
		Attributes fmi = dataset.createFileMetaInformation(tsuid);
		Attributes given = new Attributes(fmiTags.length);
		given.addSelected(dcm, fmiTags);
		// Sorted, as addNotSelected requires
		fmi.addNotSelected(given, Tag.FileMetaInformationGroupLength,
			Tag.TransferSyntaxUID);
		DicomOutputStream dos = new DicomOutputStream(stream,
			UID.ExplicitVRLittleEndian);
		dos.writeDataset(fmi, dataset);
		dos.finish();
		dos.flush();
	}

	private static void checkPath(int[] tagPath)
	{
		if ((tagPath == null) || (tagPath.length % 2 != 1))
		{
			throw new IllegalArgumentException(
				"Tag path must have an odd number of elements");
		}
		for (int i=1; i<tagPath.length; i+=2)
		{
			if (tagPath[i] < 0)
			{
				throw new IllegalArgumentException(
					"Negative item index in tag path: "+tagPath[i]);
			}
		}
	}

	private DicomAttributeUtils()
	{}
}
