package net.frameblend.output.recording;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.*;
import java.util.ArrayList;
import java.util.Arrays;

final class ReplayParityObserver implements OutputMotionBlur.ReplayObserver, AutoCloseable {
    private final GpuQueryPool queries=RenderSystem.getDevice().createTimestampQueryPool(4);
    private final ArrayList<Double> actualGpu=new ArrayList<>(), referenceGpu=new ArrayList<>();
    private final ArrayList<Double> actualCpu=new ArrayList<>(), referenceCpu=new ArrayList<>();
    private long started;
    int comparisons;
    @Override public void before(boolean reference) { started=System.nanoTime(); RenderSystem.getDevice().createCommandEncoder().writeTimestamp(queries,reference?2:0); }
    @Override public void after(boolean reference) {
        (reference?referenceCpu:actualCpu).add((System.nanoTime()-started)/1000.0);
        RenderSystem.getDevice().createCommandEncoder().writeTimestamp(queries,reference?3:1);
    }
    @Override public void compare(RenderTarget actual,RenderTarget expected) {
        try {
            byte[] a=read(actual), b=read(expected);
            if (!Arrays.equals(a,b)) {
                int pixels=0,max=0;
                for (int i=0;i<a.length;i+=4) {
                    boolean mismatch=false;
                    for(int c=0;c<4;c++){int difference=Math.abs(Byte.toUnsignedInt(a[i+c])-Byte.toUnsignedInt(b[i+c]));max=Math.max(max,difference);mismatch|=difference!=0;}
                    if(mismatch)pixels++;
                }
                dump("actual",a,actual.width,actual.height);dump("reference",b,expected.width,expected.height);
                throw new AssertionError("Replay differs from full reference: "+pixels+" pixels, max channel difference "+max);
            }
            var values=queries.getValues(0,4);double period=RenderSystem.getDevice().getDeviceInfo().timestampPeriod()/1000.0;
            if (Arrays.stream(values).allMatch(java.util.OptionalLong::isPresent)) {
                actualGpu.add((values[1].getAsLong()-values[0].getAsLong())*period);
                referenceGpu.add((values[3].getAsLong()-values[2].getAsLong())*period);
            }
            comparisons++;
        } catch (Exception e) { throw new AssertionError(e); }
    }
    private static byte[] read(RenderTarget target) throws Exception {
        var device=RenderSystem.getDevice();
        var buffer=device.createBuffer(() -> "Replay image comparison",GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,target.width*target.height*4L);
        var encoder=device.createCommandEncoder();
        encoder.copyTextureToBuffer(target.getColorTexture(),buffer,0,()->{},0);
        try (var fence=encoder.createFence()) {
            encoder.submit();
            if (!fence.awaitCompletion(5_000_000_000L)) throw new AssertionError("Image comparison GPU timeout");
        }
        try(var mapped=buffer.map(true,false)){byte[] image=new byte[target.width*target.height*4];mapped.data().get(image);return image;}
        finally {buffer.close();}
    }
    private static void dump(String name,byte[] pixels,int width,int height) throws Exception {
        var image=new java.awt.image.BufferedImage(width,height,java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<height;y++)for(int x=0;x<width;x++){
            int p=(y*width+x)*4;
            image.setRGB(x,y,0xff000000|(Byte.toUnsignedInt(pixels[p])<<16)|(Byte.toUnsignedInt(pixels[p+1])<<8)|Byte.toUnsignedInt(pixels[p+2]));
        }
        javax.imageio.ImageIO.write(image,"png",new java.io.File("replay-"+name+".png"));
    }
    private static double median(ArrayList<Double> values){if(values.isEmpty())return Double.NaN;return values.stream().skip(Math.min(8,values.size()/4)).mapToDouble(Double::doubleValue).sorted().toArray()[Math.max(0,(values.size()-Math.min(8,values.size()/4))/2)];}
    @Override public void close() {
        queries.close();
        if(comparisons>0)System.out.printf(java.util.Locale.ROOT,"[FBO TEST] Exact replay parity: %d frames; CPU median %.1f vs %.1f us, GPU median %.1f vs %.1f us (actual vs full reference).%n",comparisons,median(actualCpu),median(referenceCpu),median(actualGpu),median(referenceGpu));
    }
}
