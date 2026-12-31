package com.campus.market.module.product.image;

import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;

/** Reads only bounded JPEG APP1/TIFF IFD0 orientation; no metadata is copied. */
final class JpegExifOrientation {
    private JpegExifOrientation() {}

    static int read(byte[] jpeg) {
        if(jpeg.length<4 || unsigned(jpeg[0])!=0xff || unsigned(jpeg[1])!=0xd8) return 1;
        int offset=2;
        while(offset<jpeg.length) {
            if(unsigned(jpeg[offset++])!=0xff) return 1;
            while(offset<jpeg.length && unsigned(jpeg[offset])==0xff) offset++;
            if(offset>=jpeg.length) return 1;
            int marker=unsigned(jpeg[offset++]);
            // Scan only marker headers, never compressed scan data.
            if(marker==0xda || marker==0xd9) return 1;
            if(marker==0x01 || marker==0xd8 || (marker>=0xd0 && marker<=0xd7)) continue;
            if(offset>jpeg.length-2) return 1;
            int length=unsigned(jpeg[offset])*256+unsigned(jpeg[offset+1]);
            if(length<2 || length>jpeg.length-offset) return 1;
            int start=offset+2,end=offset+length;
            if(marker==0xe1) {
                int orientation=exif(jpeg,start,end);
                if(orientation!=0) return orientation;
            }
            offset=end;
        }
        return 1;
    }

    private static int exif(byte[] bytes,int start,int end) {
        if(end-start<14 || bytes[start]!='E' || bytes[start+1]!='x' || bytes[start+2]!='i'
                || bytes[start+3]!='f' || bytes[start+4]!=0 || bytes[start+5]!=0) return 0;
        int base=start+6;
        boolean little=bytes[base]=='I' && bytes[base+1]=='I';
        if(!little && !(bytes[base]=='M' && bytes[base+1]=='M')) return 0;
        if(u16(bytes,base+2,little)!=42) return 0;
        long relative=u32(bytes,base+4,little);
        if(relative<8 || relative>(long)end-base-2) return 0;
        int directory=base+(int)relative;
        int count=u16(bytes,directory,little);
        if(count>(end-directory-2)/12) return 0;
        for(int i=0;i<count;i++) {
            int entry=directory+2+i*12;
            if(u16(bytes,entry,little)!=0x0112) continue;
            // Orientation is a single SHORT stored inline, not an arbitrary pointer.
            if(u16(bytes,entry+2,little)!=3 || u32(bytes,entry+4,little)!=1) return 0;
            int orientation=u16(bytes,entry+8,little);
            return orientation>=1 && orientation<=8 ? orientation:0;
        }
        return 0;
    }

    static BufferedImage upright(BufferedImage source,int orientation) {
        if(orientation<2 || orientation>8) return source;
        int width=source.getWidth(),height=source.getHeight();
        var target=new BufferedImage(orientation>=5?height:width,orientation>=5?width:height,BufferedImage.TYPE_INT_RGB);
        AffineTransform transform=switch(orientation) {
            case 2 -> new AffineTransform(-1,0,0,1,width,0);
            case 3 -> new AffineTransform(-1,0,0,-1,width,height);
            case 4 -> new AffineTransform(1,0,0,-1,0,height);
            case 5 -> new AffineTransform(0,1,1,0,0,0);
            case 6 -> new AffineTransform(0,1,-1,0,height,0);
            case 7 -> new AffineTransform(0,-1,-1,0,height,width);
            case 8 -> new AffineTransform(0,-1,1,0,0,width);
            default -> throw new IllegalArgumentException("Unsupported orientation");
        };
        var graphics=target.createGraphics();
        try {
            graphics.drawImage(source,transform,null);
            return target;
        } catch(RuntimeException failure) {
            target.flush();
            throw failure;
        } finally { graphics.dispose(); }
    }

    private static int unsigned(byte value) { return value&255; }
    private static int u16(byte[] bytes,int position,boolean little) {
        int first=unsigned(bytes[position]),second=unsigned(bytes[position+1]);
        return little ? first+(second<<8):(first<<8)+second;
    }
    private static long u32(byte[] bytes,int position,boolean little) {
        long first=u16(bytes,position,little),second=u16(bytes,position+2,little);
        return little ? first+(second<<16):(first<<16)+second;
    }
}
