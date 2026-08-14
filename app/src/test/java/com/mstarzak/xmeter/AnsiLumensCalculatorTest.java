package com.mstarzak.xmeter;

import org.junit.Test;
import static org.junit.Assert.*;

public class AnsiLumensCalculatorTest {
    @Test public void calculatesNinePointLumensAndUniformity(){
        double[] lux={400,450,500,450,500,550,500,550,600};
        AnsiLumensCalculator.Result r=AnsiLumensCalculator.calculate(2.4,1.35,lux);
        assertEquals(500,r.averageLux(),0.001);assertEquals(1620,r.lumens(),0.001);
        assertEquals(400,r.minimumLux(),0);assertEquals(600,r.maximumLux(),0);
        assertEquals(66.666,r.uniformityPercent(),0.01);
    }
    @Test(expected=IllegalArgumentException.class) public void rejectsMissingPoint(){AnsiLumensCalculator.calculate(2,1,new double[8]);}
}
