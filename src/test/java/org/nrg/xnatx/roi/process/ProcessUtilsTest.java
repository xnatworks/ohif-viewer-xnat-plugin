package org.nrg.xnatx.roi.process;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * ROI workflows always carry a change justification, so they work on sites
 * that require one.
 */
class ProcessUtilsTest
{
	@Test
	void usesTheDefaultReasonWhenTheRequestGivesNone()
	{
		assertEquals(ProcessUtils.DefaultEventReason, ProcessUtils.eventReason(null));
		assertEquals(ProcessUtils.DefaultEventReason, ProcessUtils.eventReason(""));
		assertEquals(ProcessUtils.DefaultEventReason, ProcessUtils.eventReason("  "));
	}

	@Test
	void keepsTheReasonTheRequestGives()
	{
		assertEquals("Corrected contour", ProcessUtils.eventReason(" Corrected contour "));
	}
}
