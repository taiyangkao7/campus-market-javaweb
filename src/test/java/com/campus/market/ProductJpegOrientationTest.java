package com.campus.market;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.mock.web.MockMultipartFile;
import com.campus.market.module.product.image.ProductImageStorage;
import static org.assertj.core.api.Assertions.*;

class ProductJpegOrientationTest {
    @TempDir Path directory;
    static final String PRIVATE_MARKER="DO_NOT_KEEP_CAMERA_OR_GPS_METADATA";
    // Expected visual corners: top-left, top-right, bottom-left, bottom-right.
    static final Color[][] CORNERS={
        {Color.RED,Color.GREEN,Color.BLUE,Color.YELLOW},
        {Color.GREEN,Color.RED,Color.YELLOW,Color.BLUE},
        {Color.YELLOW,Color.BLUE,Color.GREEN,Color.RED},
        {Color.BLUE,Color.YELLOW,Color.RED,Color.GREEN},
        {Color.RED,Color.BLUE,Color.GREEN,Color.YELLOW},
        {Color.BLUE,Color.RED,Color.YELLOW,Color.GREEN},
        {Color.YELLOW,Color.GREEN,Color.BLUE,Color.RED},
        {Color.GREEN,Color.YELLOW,Color.RED,Color.BLUE}
    };

    @ParameterizedTest
    @CsvSource({"1,true","2,true","3,true","4,true","5,true","6,true","7,true","8,true",
                "1,false","2,false","3,false","4,false","5,false","6,false","7,false","8,false"})
    void uploadNormalizesEveryExifOrientationBeforeRemovingMetadata(int orientation,boolean little) throws Exception {
        byte[] source=inject(jpeg(),exif(orientation,little));
        var prepared=prepare(source,"phone.jpg","image/jpeg");
        var output=ImageIO.read(new java.io.ByteArrayInputStream(prepared.bytes()));
        try {
            assertCorners(output,orientation);
            assertThat(prepared.storedName()).matches("[0-9a-f]{32}[.]jpg");
            assertThat(prepared.contentType()).isEqualTo("image/jpeg");
            assertThat(new String(prepared.bytes(),StandardCharsets.ISO_8859_1))
                .doesNotContain("Exif",PRIVATE_MARKER);
        } finally {output.flush();}
    }

    @Test void xmpBeforeExifDoesNotHideTheOrientation() throws Exception {
        byte[] source=inject(inject(jpeg(),exif(6,true)),
            "http://ns.adobe.com/xap/1.0/\0<XMP>public</XMP>".getBytes(StandardCharsets.US_ASCII));
        var output=ImageIO.read(new java.io.ByteArrayInputStream(prepare(source,"xmp.jpg","image/jpeg").bytes()));
        try {assertCorners(output,6);}finally{output.flush();}
    }

    @ParameterizedTest
    @ValueSource(strings={"byte-order","magic","offset","entry-count","type","count","short-entry","zero","nine"})
    void malformedOrUnknownOrientationFallsBackSafelyWithoutCopyingMetadata(String kind) throws Exception {
        byte[] payload=exif(1,true);
        var buffer=ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN);
        switch(kind) {
            case "byte-order" -> {payload[6]='Z';payload[7]='Z';}
            case "magic" -> buffer.putShort(8,(short)0);
            case "offset" -> buffer.putInt(10,-8);
            case "entry-count" -> buffer.putShort(14,(short)0x7fff);
            case "type" -> buffer.putShort(18,(short)4);
            case "count" -> buffer.putInt(20,2);
            case "short-entry" -> payload=Arrays.copyOf(payload,23);
            case "zero" -> buffer.putShort(24,(short)0);
            case "nine" -> buffer.putShort(24,(short)9);
            default -> throw new AssertionError(kind);
        }
        var output=ImageIO.read(new java.io.ByteArrayInputStream(prepare(inject(jpeg(),payload),"bad-exif.jpg","image/jpeg").bytes()));
        try {assertCorners(output,1);}finally{output.flush();}
    }

    @Test void jpegWithoutExifAndPngKeepTheirOriginalVisualOrientation() throws Exception {
        for(String format:new String[]{"jpeg","png"}) {
            byte[] input=encode(format);
            var prepared=prepare(input,format.equals("png")?"plain.png":"plain.jpg","image/"+format);
            var output=ImageIO.read(new java.io.ByteArrayInputStream(prepared.bytes()));
            try {assertCorners(output,1);}finally{output.flush();}
        }
    }

    ProductImageStorage.Prepared prepare(byte[] input,String name,String type) {
        return new ProductImageStorage(directory.toString()).prepare(new MockMultipartFile("file",name,type,input));
    }
    static void assertCorners(BufferedImage image,int orientation) {
        assertThat(image.getWidth()).isEqualTo(orientation>=5?40:60);
        assertThat(image.getHeight()).isEqualTo(orientation>=5?60:40);
        int[] xs={image.getWidth()/4,image.getWidth()*3/4,image.getWidth()/4,image.getWidth()*3/4};
        int[] ys={image.getHeight()/4,image.getHeight()/4,image.getHeight()*3/4,image.getHeight()*3/4};
        for(int i=0;i<4;i++) {
            var actual=new Color(image.getRGB(xs[i],ys[i]));
            var expected=CORNERS[orientation-1][i];
            assertThat(actual.getRed()).as("orientation %s corner %s red",orientation,i).isCloseTo(expected.getRed(),within(20));
            assertThat(actual.getGreen()).as("orientation %s corner %s green",orientation,i).isCloseTo(expected.getGreen(),within(20));
            assertThat(actual.getBlue()).as("orientation %s corner %s blue",orientation,i).isCloseTo(expected.getBlue(),within(20));
        }
    }
    static byte[] jpeg() throws Exception {return encode("jpeg");}
    static byte[] encode(String format) throws Exception {
        var image=new BufferedImage(60,40,BufferedImage.TYPE_INT_RGB);
        var graphics=image.createGraphics();
        try {
            graphics.setColor(Color.RED);graphics.fillRect(0,0,30,20);
            graphics.setColor(Color.GREEN);graphics.fillRect(30,0,30,20);
            graphics.setColor(Color.BLUE);graphics.fillRect(0,20,30,20);
            graphics.setColor(Color.YELLOW);graphics.fillRect(30,20,30,20);
        } finally {graphics.dispose();}
        try(var out=new ByteArrayOutputStream()) {
            if(!ImageIO.write(image,format,out))throw new IllegalStateException("Missing image writer");
            return out.toByteArray();
        } finally {image.flush();}
    }
    static byte[] exif(int orientation,boolean little) {
        byte[] marker=PRIVATE_MARKER.getBytes(StandardCharsets.US_ASCII);
        var buffer=ByteBuffer.allocate(32+marker.length).order(little?ByteOrder.LITTLE_ENDIAN:ByteOrder.BIG_ENDIAN);
        buffer.put(new byte[]{'E','x','i','f',0,0});
        buffer.put((byte)(little?'I':'M')).put((byte)(little?'I':'M')).putShort((short)42).putInt(8);
        buffer.putShort((short)1).putShort((short)0x0112).putShort((short)3).putInt(1).putShort((short)orientation)
            .putShort((short)0).putInt(0).put(marker);
        return buffer.array();
    }
    static byte[] inject(byte[] jpeg,byte[] payload) throws Exception {
        try(var out=new ByteArrayOutputStream()) {
            out.write(jpeg,0,2);out.write(0xff);out.write(0xe1);
            int size=payload.length+2;out.write(size>>>8);out.write(size&255);
            out.write(payload);out.write(jpeg,2,jpeg.length-2);
            return out.toByteArray();
        }
    }
}
