package com.mstarzak.xmeter;

import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;

import java.io.Closeable;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Minimal i1D3 driver for the original X-Rite i1Display Pro family.
 *
 * Protocol details, device constants, calibration-data handling, and the
 * unlock transform include work derived from the ArgyllCMS i1d3 driver:
 * Copyright 2006-2014, Graeme W. Gill. All rights reserved.
 * The upstream driver is GPL-2.0-or-later; this derivative is distributed
 * under GPL-3.0-or-later. See the repository LICENSE and NOTICE files.
 */
final class I1DisplayPro implements Closeable {
    static final int VENDOR_ID = 0x0765;
    static final int PRODUCT_ID = 0x5020;
    private static final int PACKET = 64;
    private static final int CLOCK_HZ = 12_000_000;
    private static final int IO_TIMEOUT_MS = 2_000;
    private static final int MEASURE_TIMEOUT_MS = 25_000;
    private static final double INITIAL_INTEGRATION_SECONDS = 0.5;
    private static final int MIN_PRECISE_EDGE_COUNT = 200;
    private static final double MAX_ADAPTIVE_SECONDS = 6.0;
    private static final long[][] UNLOCK_KEYS = {
            {0xe9622e9fL, 0x8d63e133L}, // retail i1Display Pro
            {0xe01e6e0aL, 0x257462deL}, // ColorMunki Display
            {0xcaa62b2cL, 0x30815b61L}, {0xa9119479L, 0x5b168761L},
            {0x160eb6aeL, 0x14440e70L}, {0x291e41d7L, 0x51937bddL},
            {0x1abfae03L, 0xf25ac8e8L}, {0x828c43e9L, 0xcbb8a8edL},
            {0xe8d1a980L, 0xd146f7adL}, {0x171ae295L, 0x2e5c7664L},
            {0x64d8c546L, 0x4b24b4a7L}
    };

    static final class Reading {
        private final double x, y, z;
        private final boolean ambient;
        Reading(double x,double y,double z,boolean ambient){this.x=x;this.y=y;this.z=z;this.ambient=ambient;}
        double level() { return y; }
        boolean ambient() { return ambient; }
        double chromaticityX() { double s=x+y+z; return s > 0 ? x/s : 0; }
        double chromaticityY() { double s=x+y+z; return s > 0 ? y/s : 0; }
        double cct() {
            double cx=chromaticityX(), cy=chromaticityY();
            if (cy <= 0 || cx <= 0) return Double.NaN;
            double n=(cx-0.3320)/(0.1858-cy);
            return 449*n*n*n + 3525*n*n + 6823.3*n + 5520.33;
        }
    }

    private final UsbDeviceConnection connection;
    private final UsbInterface usbInterface;
    private final UsbEndpoint out;
    private final UsbEndpoint in;
    private double[] black = new double[3];
    private double[][] emissiveMatrix;
    private double[][] ambientMatrix;
    private String serial = "";
    private String firmware = "";

    I1DisplayPro(UsbDeviceConnection connection, UsbDevice device) throws DriverException {
        this.connection = connection;
        UsbInterface selected = null;
        UsbEndpoint epOut = null, epIn = null;
        for (int i=0; i<device.getInterfaceCount(); i++) {
            UsbInterface candidate=device.getInterface(i);
            for (int e=0; e<candidate.getEndpointCount(); e++) {
                UsbEndpoint endpoint=candidate.getEndpoint(e);
                if (endpoint.getType() == UsbConstants.USB_ENDPOINT_XFER_INT) {
                    if (endpoint.getDirection() == UsbConstants.USB_DIR_OUT) epOut=endpoint;
                    else epIn=endpoint;
                }
            }
            if (epOut != null && epIn != null) { selected=candidate; break; }
        }
        if (selected == null) throw new DriverException("The meter's HID endpoints were not found");
        usbInterface=selected; out=epOut; in=epIn;
        if (!connection.claimInterface(usbInterface, true))
            throw new DriverException("Android could not claim the meter interface");
    }

    void initialize() throws DriverException {
        byte[] status=command(0x0001, new byte[PACKET], IO_TIMEOUT_MS);
        if (!isHealthyStatus(status))
            throw new DriverException(String.format("Meter reports unhealthy status %02X/%d",
                    status[2]&0xff,u16(status,3)));
        firmware=ascii(command(0x0012, new byte[PACKET], IO_TIMEOUT_MS), 2, 32);
        if (isLocked()) unlock();

        byte[] internal=readInternal(0, 256);
        serial=ascii(internal, 0x10, 20);
        for (int i=0; i<3; i++) {
            long raw=u32(internal, 4+i*4);
            black[i] = raw == 0xffffffffL ? 0.0 : raw/6_000_000.0;
        }
        byte[] external=readExternal(0, 8192);
        double[][] sensors=new double[3][351];
        for (int channel=0; channel<3; channel++)
            for (int nm=0; nm<351; nm++)
                sensors[channel][nm]=f32(external, 0x26+(channel*351+nm)*4)/1000.0;
        emissiveMatrix=calibrationMatrix(sensors);

        double[] filter=new double[351];
        for (int nm=0; nm<351; nm++) filter[nm]=f32(external,0x10bc+nm*4);
        double[][] ambientSensors=new double[3][351];
        for (int c=0;c<3;c++) for(int nm=0;nm<351;nm++)
            ambientSensors[c][nm]=sensors[c][nm]*filter[nm];
        ambientMatrix=calibrationMatrix(ambientSensors);
    }

    String deviceSummary() { return "i1Display Pro · S/N " + serial + " · FW " + firmware; }

    Reading measure() throws DriverException {
        boolean ambient=diffuserIsExtended();
        double seconds=INITIAL_INTEGRATION_SECONDS;
        int clocks=(int)Math.round(seconds*CLOCK_HZ);
        byte[] args=new byte[PACKET];
        put32(args,1,clocks);
        byte[] response=command(0x0100,args,MEASURE_TIMEOUT_MS);
        long[] counts={u32(response,2),u32(response,6),u32(response,10)};
        double[] hz=adaptiveFrequencies(counts,seconds);
        blinkAfterMeasurement();
        if (Arrays.stream(hz).anyMatch(v -> v > 250_000.0))
            throw new DriverException("Meter is saturated; reduce the light reaching the sensor");
        double[][] matrix=ambient ? ambientMatrix : emissiveMatrix;
        double[] xyz=multiply(matrix,hz);
        return new Reading(Math.max(0,xyz[0]),Math.max(0,xyz[1]),Math.max(0,xyz[2]),ambient);
    }

    boolean diffuserIsExtended() throws DriverException {
        byte[] response=command(0x9400,new byte[PACKET],IO_TIMEOUT_MS);
        return response[1] != 0;
    }

    private double[] adaptiveFrequencies(long[] counts,double seconds) throws DriverException {
        double[] hz=new double[3];
        int[] edges=adaptiveEdgeCounts(counts,seconds);
        int mask=0;
        for(int i=0;i<3;i++) {
            hz[i]=0.5*counts[i]/seconds;
            if(edges[i]>0)mask|=1<<i;
        }
        if(mask!=0) {
            byte[] args=new byte[PACKET];
            for(int i=0;i<3;i++)put16(args,1+i*2,edges[i]);
            args[7]=(byte)mask;
            byte[] response=command(0x0200,args,MEASURE_TIMEOUT_MS);
            for(int i=0;i<3;i++)if((mask&(1<<i))!=0) {
                long periodClocks=u32(response,2+i*4);
                if(periodClocks>0)hz[i]=0.5*edges[i]*CLOCK_HZ/periodClocks;
            }
        }
        for(int i=0;i<3;i++)hz[i]=Math.max(0.0,hz[i]-black[i]);
        return hz;
    }

    static int[] adaptiveEdgeCounts(long[] counts,double seconds) {
        if(counts==null||counts.length!=3||!(seconds>0))throw new IllegalArgumentException("Three channel counts and a positive integration time are required");
        int[] edges=new int[3];
        for(int i=0;i<3;i++) {
            if(counts[i]>=MIN_PRECISE_EDGE_COUNT)continue;
            double hz=0.5*counts[i]/seconds;
            int target=(int)Math.floor(2.0*hz*MAX_ADAPTIVE_SECONDS);
            target=Math.max(2,Math.min(MIN_PRECISE_EDGE_COUNT,target));
            edges[i]=target&~1;
        }
        return edges;
    }

    private void blinkAfterMeasurement() {
        byte[] args=new byte[PACKET];
        args[1]=1; // flash
        args[2]=0;
        args[3]=(byte)Math.min(255,Math.round(0.12f*CLOCK_HZ/(1<<19)));
        args[4]=1;
        try { command(0x2100,args,IO_TIMEOUT_MS); }
        catch(DriverException ignored) { /* A cosmetic LED failure must not discard a valid reading. */ }
    }

    private boolean isLocked() throws DriverException {
        byte[] response=command(0x0020,new byte[PACKET],IO_TIMEOUT_MS);
        return response[2] == 0 && response[3] != 0;
    }

    private void unlock() throws DriverException {
        for (long[] key:UNLOCK_KEYS) {
            byte[] challenge=command(0x9900,new byte[PACKET],IO_TIMEOUT_MS);
            byte[] response=createUnlockResponse(key,challenge);
            byte[] result=command(0x9a00,response,IO_TIMEOUT_MS);
            if ((result[2]&0xff)==0x77 && !isLocked()) return;
        }
        throw new DriverException("This i1Display Pro variant uses an unknown unlock key");
    }

    private byte[] readInternal(int address,int length) throws DriverException {
        byte[] result=new byte[length];
        for(int done=0;done<length;) {
            int count=Math.min(60,length-done); byte[] args=new byte[PACKET];
            args[1]=(byte)(address+done); args[2]=(byte)count;
            byte[] response=command(0x0800,args,IO_TIMEOUT_MS);
            System.arraycopy(response,4,result,done,count); done+=count;
        }
        return result;
    }

    private byte[] readExternal(int address,int length) throws DriverException {
        byte[] result=new byte[length];
        for(int done=0;done<length;) {
            int count=Math.min(59,length-done); int current=address+done;
            byte[] args=new byte[PACKET]; args[1]=(byte)(current>>8); args[2]=(byte)current; args[3]=(byte)count;
            byte[] response=command(0x1200,args,IO_TIMEOUT_MS);
            System.arraycopy(response,5,result,done,count); done+=count;
        }
        return result;
    }

    private synchronized byte[] command(int code,byte[] packet,int timeout) throws DriverException {
        int major=(code>>8)&0xff; packet[0]=(byte)major;
        if(major==0) packet[1]=(byte)code;
        int written=connection.bulkTransfer(out,packet,PACKET,timeout);
        if(written!=PACKET) throw new DriverException("USB write failed ("+written+"/64 bytes)");
        byte[] response=new byte[PACKET];
        int read=connection.bulkTransfer(in,response,PACKET,timeout);
        if(read!=PACKET) throw new DriverException("USB response failed ("+read+"/64 bytes)");
        int status=response[0]&0xff;
        if(status!=0) throw new DriverException(String.format("Meter returned error 0x%02X",status));
        if(code!=0x9400 && code!=0x1000 && (response[1]&0xff)!=major)
            throw new DriverException("Meter returned an out-of-sequence response");
        return response;
    }

    static byte[] createUnlockResponse(long[] key,byte[] challenge) {
        byte[] sc=new byte[8], sr=new byte[16], result=new byte[PACKET];
        for(int i=0;i<8;i++) sc[i]=(byte)(challenge[3]^challenge[35+i]);
        long c0=u8(sc[3])<<24|u8(sc[0])<<16|u8(sc[4])<<8|u8(sc[6]);
        long c1=u8(sc[1])<<24|u8(sc[7])<<16|u8(sc[2])<<8|u8(sc[5]);
        long nk0=(-key[0])&0xffffffffL,nk1=(-key[1])&0xffffffffL;
        long[] co={(-key[0]-c1)&0xffffffffL,(-key[1]-c0)&0xffffffffL,(c1*nk0)&0xffffffffL,(c0*nk1)&0xffffffffL};
        long sum=0; for(byte b:sc)sum+=u8(b);
        for(int shift=0;shift<32;shift+=8){sum+=(nk0>>shift)&255;sum+=(nk1>>shift)&255;}
        int s0=(int)sum&255,s1=(int)(sum>>8)&255;
        int[] v={(int)(co[0]>>16)+s0,(int)(co[2]>>8)-s1,(int)co[3]+s1,(int)(co[1]>>16)+s0,
                (int)(co[2]>>16)-s1,(int)(co[3]>>16)-s0,(int)(co[1]>>24)-s0,(int)co[0]-s1,
                (int)(co[3]>>8)+s0,(int)(co[2]>>24)-s1,(int)(co[0]>>8)+s0,(int)(co[1]>>8)-s1,
                (int)co[1]+s1,(int)(co[3]>>24)+s1,(int)co[2]+s0,(int)(co[0]>>24)-s0};
        for(int i=0;i<16;i++) sr[i]=(byte)v[i];
        for(int i=0;i<16;i++) result[24+i]=(byte)(challenge[2]^sr[i]);
        return result;
    }

    /** i1D3 status is healthy when its flag is set or its secondary value is >= 5. */
    static boolean isHealthyStatus(byte[] response) {
        return response.length >= 5 && (response[2] != 0 || u16(response,3) >= 5);
    }

    /** Least-squares mapping from this meter's spectral sensitivities to CIE XYZ. */
    static double[][] calibrationMatrix(double[][] sensor) throws DriverException {
        double[][] gram=new double[3][3], target=new double[3][3];
        for(int i=0;i<351;i++) {
            double nm=380+i; double[] cie=cie1931(nm);
            for(int a=0;a<3;a++) for(int b=0;b<3;b++) {
                gram[a][b]+=sensor[a][i]*sensor[b][i];
                target[a][b]+=sensor[a][i]*(0.683*cie[b]);
            }
        }
        double[][] inv=invert3(gram), result=new double[3][3];
        for(int xyz=0;xyz<3;xyz++) for(int channel=0;channel<3;channel++)
            for(int k=0;k<3;k++) result[xyz][channel]+=inv[channel][k]*target[k][xyz];
        return result;
    }

    // Smooth analytic fit to the CIE 1931 2-degree standard observer.
    private static double[] cie1931(double w) {
        double x=1.056*g(w,599.8,37.9,31.0)+0.362*g(w,442.0,16.0,26.7)-0.065*g(w,501.1,20.4,26.2);
        double y=0.821*g(w,568.8,46.9,40.5)+0.286*g(w,530.9,16.3,31.1);
        double z=1.217*g(w,437.0,11.8,36.0)+0.681*g(w,459.0,26.0,13.8);
        return new double[]{x,y,z};
    }
    private static double g(double w,double mean,double left,double right){double s=w<mean?left:right;double q=(w-mean)/s;return Math.exp(-0.5*q*q);}
    private static double[][] invert3(double[][] m)throws DriverException{
        double d=m[0][0]*(m[1][1]*m[2][2]-m[1][2]*m[2][1])-m[0][1]*(m[1][0]*m[2][2]-m[1][2]*m[2][0])+m[0][2]*(m[1][0]*m[2][1]-m[1][1]*m[2][0]);
        if(Math.abs(d)<1e-30)throw new DriverException("Meter calibration data is singular");
        return new double[][]{{(m[1][1]*m[2][2]-m[1][2]*m[2][1])/d,(m[0][2]*m[2][1]-m[0][1]*m[2][2])/d,(m[0][1]*m[1][2]-m[0][2]*m[1][1])/d},{(m[1][2]*m[2][0]-m[1][0]*m[2][2])/d,(m[0][0]*m[2][2]-m[0][2]*m[2][0])/d,(m[0][2]*m[1][0]-m[0][0]*m[1][2])/d},{(m[1][0]*m[2][1]-m[1][1]*m[2][0])/d,(m[0][1]*m[2][0]-m[0][0]*m[2][1])/d,(m[0][0]*m[1][1]-m[0][1]*m[1][0])/d}};
    }
    private static double[] multiply(double[][]m,double[]v){return new double[]{m[0][0]*v[0]+m[0][1]*v[1]+m[0][2]*v[2],m[1][0]*v[0]+m[1][1]*v[1]+m[1][2]*v[2],m[2][0]*v[0]+m[2][1]*v[1]+m[2][2]*v[2]};}
    private static long u8(byte b){return b&255L;}
    private static int u16(byte[]b,int o){return (int)(u8(b[o])|u8(b[o+1])<<8);}
    private static long u32(byte[]b,int o){return u8(b[o])|u8(b[o+1])<<8|u8(b[o+2])<<16|u8(b[o+3])<<24;}
    private static float f32(byte[]b,int o){return Float.intBitsToFloat((int)u32(b,o));}
    private static void put16(byte[]b,int o,int v){b[o]=(byte)v;b[o+1]=(byte)(v>>8);}
    private static void put32(byte[]b,int o,int v){for(int i=0;i<4;i++)b[o+i]=(byte)(v>>(8*i));}
    private static String ascii(byte[]b,int o,int n){int end=o;while(end<o+n&&end<b.length&&b[end]!=0)end++;return new String(b,o,end-o,StandardCharsets.US_ASCII).trim();}

    @Override public void close(){connection.releaseInterface(usbInterface);connection.close();}
    static final class DriverException extends Exception { DriverException(String message){super(message);} }
}
