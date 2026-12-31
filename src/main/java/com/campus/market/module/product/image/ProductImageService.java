package com.campus.market.module.product.image;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.*;
import org.springframework.web.multipart.MultipartFile;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.*;
import com.campus.market.common.status.Role;

@Service
public class ProductImageService {
    private final ProductImageRepository images;
    private final ProductImageStorage storage;
    private final ActorAccess access;
    public ProductImageService(ProductImageRepository images,ProductImageStorage storage,ActorAccess access) {
        this.images=images; this.storage=storage; this.access=access;
    }
    public record Uploaded(String imagePath) {}
    public record Content(String contentType,byte[] bytes) {}

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Uploaded upload(SessionUser actor,MultipartFile file) {
        var owner=access.active(actor);
        var prepared=storage.prepare(file);
        if(!TransactionSynchronizationManager.isSynchronizationActive())
            throw new IllegalStateException("Image upload requires a transaction");
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCompletion(int status) {
                if(status!=STATUS_COMMITTED) storage.delete(prepared.storedName());
            }
        });
        storage.write(prepared);
        access.active(actor);
        images.insert(owner.id(),prepared);
        return new Uploaded(ProductImageRepository.path(prepared.storedName()));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public java.util.List<Uploaded> uploadBatch(SessionUser actor,java.util.List<MultipartFile> files) {
        if(files==null || files.size()>5) throw invalid();
        var result=new java.util.ArrayList<Uploaded>();
        for(var file:files) result.add(upload(actor,file));
        return java.util.List.copyOf(result);
    }

    @Transactional(readOnly=true)
    public List<String> viewerGallery(SessionUser actor,long productId,long sellerId) {
        var verified=access.active(actor);
        if(verified.id()!=sellerId && verified.role()!=Role.ADMIN)
            throw new com.campus.market.common.exception.BusinessException(ErrorCode.FORBIDDEN);
        return images.attached(productId,sellerId);
    }

    public static final int MAX_IMAGES=5;

    /** The first path is the cover. imagePath is retained for old one-image API clients. */
    public List<String> selection(String legacy,List<String> paths) {
        var result=new ArrayList<String>(paths==null ? List.of() : paths);
        if(legacy!=null && !legacy.isBlank()) {
            if(!result.isEmpty()) throw invalid();
            result.add(legacy);
        }
        if(result.size()>MAX_IMAGES || result.stream().anyMatch(path->path==null
                || !path.matches("/uploads/products/[0-9a-f]{32}[.](png|jpg)"))
                || new HashSet<>(result).size()!=result.size())
            throw new ProductImageException(ErrorCode.INVALID_ARGUMENT,"最多选择5张不同的有效商品图片");
        return List.copyOf(result);
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public List<String> requireSelection(SessionUser actor,List<String> paths,Long productId) {
        var owner=access.active(actor);
        selection(null,paths);
        // Same lock order for galleries that share an upload; order in the form is preserved.
        for(String path:paths.stream().sorted().toList()) {
            var image=images.lock(path).orElseThrow(ProductImageService::invalid);
            if(image.ownerId()!=owner.id()) throw invalid();
            if(image.productId()!=null && !image.productId().equals(productId))
                throw new ProductImageException(ErrorCode.STATE_CONFLICT,"该图片已经用于其他商品，请重新上传");
            if((image.productId()==null && !image.unexpired()) || !storage.exists(image.storedName()))
                throw invalid();
        }
        return List.copyOf(paths);
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public void synchronize(SessionUser actor,List<String> paths,long productId) {
        // Product is locked by the shared state service, or newly inserted in this transaction.
        // Detach and reattach in one transaction so cover swaps never violate position uniqueness.
        images.detachAll(productId);
        for(int i=0;i<paths.size();i++) {
            if(images.attach(paths.get(i),actor.id(),productId,i+1)!=1)
                throw new ProductImageException(ErrorCode.STATE_CONFLICT,"图片状态已变化，请重新选择");
        }
    }

    @Transactional(readOnly=true)
    public List<String> attached(SessionUser actor,long productId) {
        return images.attached(productId,access.active(actor).id());
    }

    /** Only trusted owner paths are rendered, including on invalid form submissions. */
    @Transactional(readOnly=true)
    public List<String> previews(SessionUser actor,List<String> paths,Long productId) {
        var owner=access.active(actor);
        if(paths==null) return List.of();
        return paths.stream().filter(Objects::nonNull).distinct().limit(MAX_IMAGES).filter(path->{
            var image=images.lookup(path);
            return image.isPresent() && image.get().ownerId()==owner.id()
                && (image.get().productId()==null ? image.get().unexpired() : image.get().productId().equals(productId))
                && storage.exists(image.get().storedName());
        }).toList();
    }

    @Transactional(readOnly=true)
    public List<String> publicGallery(long productId) { return images.publicGallery(productId); }

    @Transactional(readOnly=true)
    public Content read(SessionUser actor,String name) {
        var image=images.find(name).orElseThrow(()->notFound());
        var verified=actor==null ? null : access.active(actor);
        boolean privileged=verified!=null && (verified.id()==image.ownerId() || verified.role()==Role.ADMIN);
        if(!image.unexpired() || (!privileged && !image.publicVisible())) throw notFound();
        return new Content(image.contentType(),storage.read(image.storedName()));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public int purgeExpired() {
        int deleted=0;
        for(var image:images.expiredForUpdate()) {
            if(storage.delete(image.storedName())) {
                images.deleteExpired(image.imagePath()); deleted++;
            }
        }
        return deleted;
    }
    private static ProductImageException invalid() {
        return new ProductImageException(ErrorCode.INVALID_ARGUMENT,"图片不存在、已过期或不属于当前账号，请重新选择");
    }
    private static ProductImageException notFound() {
        return new ProductImageException(ErrorCode.NOT_FOUND,"图片不存在或不可查看");
    }
}
