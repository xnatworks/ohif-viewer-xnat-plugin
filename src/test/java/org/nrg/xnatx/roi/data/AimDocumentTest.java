package org.nrg.xnatx.roi.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.nrg.xnatx.plugin.PluginCode;
import org.nrg.xnatx.plugin.PluginException;
import org.nrg.xnatx.roi.Constants;
import org.nrg.xnatx.roi.process.AimConversionHelper;

/**
 * An XML document that is not an AIM ImageAnnotationCollection is rejected
 * with HTTP 422 (Unprocessable Entity), on upload and on conversion.
 */
class AimDocumentTest
{
	private static final byte[] NOT_AIM =
		"<?xml version=\"1.0\"?><notAim xmlns=\"urn:example\"/>"
			.getBytes(StandardCharsets.UTF_8);

	@Test
	void wrongRootElementIsRejectedOnUploadAndConversion()
	{
		PluginException upload = assertThrows(PluginException.class,
			() -> new AimRoiCollection("upload", NOT_AIM));
		assertEquals(PluginCode.HttpUnprocessableEntity, upload.getCode());

		RoiCollection stored = (RoiCollection) Proxy.newProxyInstance(
			getClass().getClassLoader(), new Class<?>[] {RoiCollection.class},
			(proxy, method, args) ->
			{
				switch (method.getName())
				{
					case "getType":
						return Constants.AIM;
					case "getStream":
						return new ByteArrayInputStream(NOT_AIM);
					default:
						throw new UnsupportedOperationException(method.getName());
				}
			});
		PluginException conversion = assertThrows(PluginException.class,
			() -> new AimConversionHelper(stored, Constants.RtStruct, null).convert());
		assertEquals(PluginCode.HttpUnprocessableEntity, conversion.getCode());
	}
}
