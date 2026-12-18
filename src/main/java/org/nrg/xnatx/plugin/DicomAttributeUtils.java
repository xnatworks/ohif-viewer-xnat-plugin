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
 * Helpers for dcm4che 5 {@link Attributes} that stand in for dcm4che 2
 * {@code DicomObject} methods with no direct equivalent: tag paths through
 * nested sequences, and string arrays with a default value.
 *
 * <p>A tag path has the form {@code {seqTag, itemIndex, seqTag, itemIndex,
 * ..., tag}}: an odd number of ints, alternating sequence tags and zero-based
 * item indexes, ending in the tag of the element itself.</p>
 */
public final class DicomAttributeUtils
{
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
	 * Returns a copy of the attributes without Pixel Data.
	 */
	public static Attributes withoutPixelData(Attributes dcm)
	{
		Attributes copy = new Attributes(dcm.size());
		copy.addNotSelected(dcm, Tag.PixelData);
		return copy;
	}

	/**
	 * Writes the attributes as a DICOM Part 10 file (preamble, "DICM", file
	 * meta information, data set), as dcm4che 2's
	 * {@code DicomOutputStream.writeDicomFile()} did. File meta information
	 * elements (group 0002) found in {@code dcm} are written as the file meta
	 * header and their transfer syntax is used for the data set. If there are
	 * none, a header is created for Implicit VR Little Endian.
	 */
	public static void writePart10(Attributes dcm, OutputStream stream)
		throws IOException
	{
		int[] fmiTags = Arrays.stream(dcm.tags())
			.filter(tag -> (tag >>> 16) == 0x0002)
			.toArray();
		Attributes dataset = new Attributes(dcm.size());
		dataset.addNotSelected(dcm, fmiTags);
		Attributes fmi;
		if (fmiTags.length > 0)
		{
			fmi = new Attributes(fmiTags.length);
			fmi.addSelected(dcm, fmiTags);
		}
		else
		{
			fmi = dataset.createFileMetaInformation(UID.ImplicitVRLittleEndian);
		}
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
	}

	private DicomAttributeUtils()
	{}
}
