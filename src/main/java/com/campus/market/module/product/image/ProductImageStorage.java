package com.campus.market.module.product.image;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import javax.imageio.*;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;
import com.campus.market.common.api.ErrorCode;

/** Uploaded bytes are decoded and re-encoded; client names never become paths. */
@Component
public class ProductImageStorage {
    public static final int MAX_BYTES=5*1024*1024;
    private static final int MAX_EDGE=4096;
    private static final long MAX_PIXELS=12_000_000;
    private static final String FILE_PATTERN="[0-9a-f]{32}\\.(png|jpg)";
    private static final Logger log=LoggerFactory.getLogger(ProductImageStorage.class);
    private final Path root;
    public ProductImageStorage(@Value("${market.product-images.directory:${MARKET_UPLOAD_DIR:./uploads/products}}") String directory) {
        root=Path.of(directory).toAbsolutePath().normalize();
    }
    public record Prepared(String storedName,String contentType,byte[] bytes) {}
    public Prepared prepare(MultipartFile file) {
        if(file==null || file.isEmpty()) throw invalid("请选择PNG或JPEG图片");
        if(file.getSize()>MAX_BYTES) throw tooLarge();
        String name=Objects.toString(file.getOriginalFilename(),"").toLowerCase(Locale.ROOT);
        String type=Objects.toString(file.getContentType(),"").toLowerCase(Locale.ROOT);
        boolean png=name.endsWith(".png") && type.equals("image/png");
        boolean jpeg=(name.endsWith(".jpg") || name.endsWith(".jpeg")) && type.equals("image/jpeg");
        if(name.contains("/") || name.contains("\\") || (!png && !jpeg))
            throw invalid("仅支持扩展名和类型一致的PNG或JPEG图片");
        byte[] data;
        try(var input=file.getInputStream()) { data=input.readNBytes(MAX_BYTES+1); }
        catch(IOException failure) { throw invalid("图片读取失败，请重新选择文件"); }
        if(data.length==0) throw invalid("图片内容为空");
        if(data.length>MAX_BYTES) throw tooLarge();
        BufferedImage image;
        try(var input=new MemoryCacheImageInputStream(new ByteArrayInputStream(data))) {
            var readers=ImageIO.getImageReaders(input);
            if(!readers.hasNext()) throw invalid("文件不是可读取的PNG或JPEG图片");
            var reader=readers.next();
            try {
                String format=reader.getFormatName().toLowerCase(Locale.ROOT);
                if(!(png && format.equals("png")) && !(jpeg && (format.equals("jpeg") || format.equals("jpg"))))
                    throw invalid("图片实际内容与文件类型不一致");
                reader.setInput(input,true,true);
                int width=reader.getWidth(0),height=reader.getHeight(0);
                if(width<1 || height<1 || width>MAX_EDGE || height>MAX_EDGE || (long)width*height>MAX_PIXELS)
                    throw invalid("图片宽高各不能超过4096像素，且总像素不能超过1200万");
                image=reader.read(0);
                if(image==null) throw invalid("图片内容不完整");
            } finally { reader.dispose(); }
        } catch(IOException failure) { throw invalid("图片损坏或内容不完整"); }
        // Apply the original JPEG orientation to the pixels before removing all metadata.
        try(var output=new ByteArrayOutputStream()) {
            if(jpeg) {
                var upright=JpegExifOrientation.upright(image,JpegExifOrientation.read(data));
                if(upright!=image) { image.flush(); image=upright; }
            }
            if(!ImageIO.write(image,png ? "png" : "jpeg",output)) throw invalid("图片格式暂不支持");
            if(output.size()>MAX_BYTES) throw tooLarge();
            String storedName=UUID.randomUUID().toString().replace("-","")+(png ? ".png" : ".jpg");
            return new Prepared(storedName,png ? "image/png" : "image/jpeg",output.toByteArray());
        } catch(IOException failure) { throw invalid("图片处理失败，请换一张图片"); }
        finally { image.flush(); }
    }
    public void write(Prepared image) {
        Path target=resolve(image.storedName());
        Path staging=root.resolve(image.storedName()+".part");
        try {
            Files.createDirectories(root);
            Files.write(staging,image.bytes(),StandardOpenOption.CREATE_NEW);
            try { Files.move(staging,target,StandardCopyOption.ATOMIC_MOVE); }
            catch(AtomicMoveNotSupportedException ignored) { Files.move(staging,target); }
        } catch(IOException failure) {
            try { Files.deleteIfExists(staging); } catch(IOException ignored) { }
            throw new ProductImageException(ErrorCode.SYSTEM_ERROR,"图片保存失败，请稍后重试");
        }
    }
    public boolean exists(String name) {
        return Files.isRegularFile(resolve(name),LinkOption.NOFOLLOW_LINKS);
    }
    public byte[] read(String name) {
        try {
            Path path=resolve(name);
            if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)) throw notFound();
            try(var input=Files.newInputStream(path)) {
                byte[] bytes=input.readNBytes(MAX_BYTES+1);
                if(bytes.length==0 || bytes.length>MAX_BYTES) throw notFound();
                return bytes;
            }
        } catch(IOException failure) { throw notFound(); }
    }
    public boolean delete(String name) {
        try { Files.deleteIfExists(resolve(name)); return true; }
        catch(IOException failure) {
            log.warn("Product image cleanup failed; file retained for inspection");
            return false;
        }
    }
    private Path resolve(String name) {
        if(name==null || !name.matches(FILE_PATTERN)) throw notFound();
        return root.resolve(name);
    }
    private static ProductImageException invalid(String message) { return new ProductImageException(ErrorCode.INVALID_ARGUMENT,message); }
    private static ProductImageException tooLarge() { return new ProductImageException(ErrorCode.PAYLOAD_TOO_LARGE,"图片不能超过5MB，请压缩后重新选择"); }
    private static ProductImageException notFound() { return new ProductImageException(ErrorCode.NOT_FOUND,"图片不存在或不可查看"); }
}
