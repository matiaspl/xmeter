package com.mstarzak.xmeter;

import org.junit.Test;
import static org.junit.Assert.*;

public class I1DisplayProTest {
    @Test public void status0800IsHealthy() {
        byte[] response=new byte[64];
        response[3]=8;
        assertTrue(I1DisplayPro.isHealthyStatus(response));
    }

    @Test public void zeroStatusIsUnhealthy() {
        assertFalse(I1DisplayPro.isHealthyStatus(new byte[64]));
    }

    @Test public void unlockResponseIsDeterministicAndOnlyUsesPayloadRange() {
        byte[] challenge=new byte[64]; for(int i=0;i<challenge.length;i++)challenge[i]=(byte)(i*7+3);
        byte[] a=I1DisplayPro.createUnlockResponse(new long[]{0xe9622e9fL,0x8d63e133L},challenge);
        byte[] b=I1DisplayPro.createUnlockResponse(new long[]{0xe9622e9fL,0x8d63e133L},challenge);
        assertArrayEquals(a,b);
        for(int i=0;i<64;i++)if(i<24||i>=40)assertEquals(0,a[i]);
    }

    @Test public void calibrationMapsSensorBasisToPositiveLuminance() throws Exception {
        double[][] sensor=new double[3][351];
        for(int i=0;i<351;i++){sensor[0][i]=Math.exp(-Math.pow((i-70)/30.0,2));sensor[1][i]=Math.exp(-Math.pow((i-175)/40.0,2));sensor[2][i]=Math.exp(-Math.pow((i-270)/35.0,2));}
        double[][] matrix=I1DisplayPro.calibrationMatrix(sensor);
        assertEquals(3,matrix.length); assertTrue(Double.isFinite(matrix[1][1])); assertTrue(matrix[1][1]>0);
    }

    @Test public void adaptiveMeasurementLeavesWellCountedChannelsAlone() {
        assertArrayEquals(new int[]{0,0,0},I1DisplayPro.adaptiveEdgeCounts(new long[]{200,500,1000},0.5));
    }

    @Test public void adaptiveMeasurementUsesEvenBoundedEdgeCounts() {
        assertArrayEquals(new int[]{2,60,200},I1DisplayPro.adaptiveEdgeCounts(new long[]{0,5,199},0.5));
    }
}
