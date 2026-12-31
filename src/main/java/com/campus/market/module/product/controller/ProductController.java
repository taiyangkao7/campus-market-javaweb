package com.campus.market.module.product.controller;

import java.io.IOException;
import java.util.*;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import org.springframework.web.multipart.*;
import org.springframework.web.util.WebUtils;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import com.campus.market.common.api.*;
import com.campus.market.common.auth.*;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.page.PageResult;
import com.campus.market.common.web.*;
import com.campus.market.module.catalog.service.DictionaryService;
import com.campus.market.module.product.dto.ProductForm;
import com.campus.market.module.product.repository.ProductRepository;
import com.campus.market.module.product.service.ProductService;
import com.campus.market.module.product.image.*;
import com.campus.market.module.trade.service.TradeStateService;
import com.campus.market.module.user.service.OwnProfileService;

@Controller
public class ProductController {
    private final ProductService products;
    private final SessionManager sessions;
    private final DictionaryService dictionaries;
    private final ErrorResponder errors;
    private final ProductImageService images;
    private final TradeStateService states;
    private final OwnProfileService profiles;
    public ProductController(ProductService products,SessionManager sessions,
            DictionaryService dictionaries,ErrorResponder errors,ProductImageService images,TradeStateService states,
            OwnProfileService profiles) {
        this.products=products; this.sessions=sessions;
        this.dictionaries=dictionaries; this.errors=errors; this.images=images; this.states=states;
        this.profiles=profiles;
    }
    @InitBinder("productForm")
    void fields(WebDataBinder binder) {
        FormSupport.allow(binder,"title","categoryId","areaId","building","price","conditionText",
            "description","courseName","major","edition","isbn","imagePath","imagePaths","file","cover","_csrf");
        binder.setAutoGrowCollectionLimit(5);
    }
    @GetMapping("/product/new")
    public String createPage(HttpServletRequest request,Model model) {
        var actor=sessions.require(request);
        var form=new ProductForm();
        formModel(model,actor,form,null);
        model.addAttribute("productForm",form);
        return "product/form";
    }
    @GetMapping("/product/{id}/edit")
    public String editPage(@PathVariable long id,HttpServletRequest request,Model model) {
        var actor=sessions.require(request);
        var form=products.editForm(actor,id);
        formModel(model,actor,form,id);
        model.addAttribute("productForm",form);
        return "product/form";
    }
    @PostMapping(value="/product/create",consumes={MediaType.APPLICATION_FORM_URLENCODED_VALUE,MediaType.MULTIPART_FORM_DATA_VALUE})
    public ModelAndView create(@Valid @ModelAttribute("productForm") ProductForm form,BindingResult binding,
            Model model,HttpServletRequest request,HttpServletResponse response,RedirectAttributes redirect) throws IOException {
        return save(null,form,binding,model,request,response,redirect);
    }
    @PostMapping(value="/product/{id}/update",consumes={MediaType.APPLICATION_FORM_URLENCODED_VALUE,MediaType.MULTIPART_FORM_DATA_VALUE})
    public ModelAndView update(@PathVariable long id,@Valid @ModelAttribute("productForm") ProductForm form,BindingResult binding,
            Model model,HttpServletRequest request,HttpServletResponse response,RedirectAttributes redirect) throws IOException {
        return save(id,form,binding,model,request,response,redirect);
    }
    private ModelAndView save(Long id,ProductForm form,BindingResult binding,Model model,HttpServletRequest request,
            HttpServletResponse response,RedirectAttributes redirect) throws IOException {
        var actor=sessions.require(request);
        // Recheck editable ownership before retaining any newly uploaded pictures.
        if(id!=null) products.editForm(actor,id);
        var fields=FormSupport.fields(binding,request);
        if(form.getBuilding()==null) fields.putIfAbsent("building","请选择楼栋");
        String[] buildingValues=request.getParameterValues("building");
        if(buildingValues!=null && buildingValues.length!=1) fields.put("building","只能选择一个楼栋");
        ErrorCode failureCode=ErrorCode.INVALID_ARGUMENT;
        var files=new ArrayList<MultipartFile>();
        var multi=WebUtils.getNativeRequest(request,MultipartHttpServletRequest.class);
        if(multi!=null) {
            if(multi.getMultiFileMap().keySet().stream().anyMatch(name->!name.equals("file")))
                fields.put("form","提交了不允许的文件字段");
            files.addAll(multi.getFiles("file").stream().filter(file->!file.isEmpty()).toList());
        }
        try {
            var selected=new ArrayList<>(images.selection(form.getImagePath(),form.getImagePaths()));
            if(selected.size()+files.size()>ProductImageService.MAX_IMAGES)
                throw new ProductImageException(ErrorCode.INVALID_ARGUMENT,"每件商品最多5张图片，请移除多余图片后重试");
            String[] covers=request.getParameterValues("cover");
            if(covers!=null && covers.length>1) throw new ProductImageException(ErrorCode.INVALID_ARGUMENT,"只能选择一张封面");
            String cover=covers==null ? null:covers[0];
            int newCover=-1;
            String savedCover=null;
            if(cover!=null && !cover.isBlank()) {
                if(cover.startsWith("file:")) {
                    try { newCover=Integer.parseInt(cover.substring(5)); }
                    catch(NumberFormatException exception) { throw new ProductImageException(ErrorCode.INVALID_ARGUMENT,"封面选择不正确"); }
                    if(newCover<0 || newCover>=files.size())
                        throw new ProductImageException(ErrorCode.INVALID_ARGUMENT,"封面选择不正确");
                } else if(cover.startsWith("path:") && selected.contains(cover.substring(5))) savedCover=cover.substring(5);
                else throw new ProductImageException(ErrorCode.INVALID_ARGUMENT,"封面选择不正确");
            }
            if(!fields.containsKey("form") && !fields.containsKey("imagePaths") && !fields.containsKey("imagePath")) {
                var uploaded=images.uploadBatch(actor,files);
                if(newCover>=0) savedCover=uploaded.get(newCover).imagePath();
                selected.addAll(uploaded.stream().map(ProductImageService.Uploaded::imagePath).toList());
                if(savedCover!=null) { selected.remove(savedCover); selected.addFirst(savedCover); }
                form.setImagePath(null);
                form.setImagePaths(selected);
                if(fields.isEmpty()) {
                    if(id==null) products.create(actor,form); else products.update(actor,id,form);
                    redirect.addFlashAttribute("successMessage",id==null
                        ?"商品已提交，等待管理员审核":"修改已保存，需要重新审核；下架商品仍保持下架");
                    return new ModelAndView("redirect:/user/products");
                }
            }
        } catch(ProductImageException exception) {
            failureCode=exception.error();
            fields.put("file",exception.fieldMessage());
        } catch(BusinessException exception) {
            if(exception.error()!=ErrorCode.INVALID_ARGUMENT) throw exception;
            fields.put("form","所选分类或校园区域不可用，请重新选择");
        }
        formModel(model,actor,form,id);
        return FormSupport.invalid("product/form",id==null?"发布闲置":"修改商品",fields,
            failureCode,model,errors,request,response);
    }
    @PostMapping("/product/{id}/{action:off-shelf|republish|delete}")
    public String action(@PathVariable long id,@PathVariable String action,HttpServletRequest request,
            RedirectAttributes redirect) {
        if(request.getParameterMap().keySet().stream().anyMatch(key->!key.equals("_csrf")))
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
        act(sessions.require(request),id,action);
        redirect.addFlashAttribute("successMessage",switch(action) {
            case "delete" -> "商品已从我的商品中删除，交易历史仍保留";
            case "republish" -> "商品已重新提交审核，审核通过后才会公开";
            default -> "商品已下架";
        });
        return "redirect:/user/products";
    }
    @ResponseBody @PostMapping(value="/api/products/create",consumes=MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<ProductService.State> createApi(@Valid @RequestBody ProductForm form,HttpServletRequest request) {
        return ApiResponse.success(products.create(sessions.require(request),form));
    }
    @ResponseBody @PostMapping(value="/api/products/{id}/update",consumes=MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<TradeStateService.ProductState> updateApi(@PathVariable long id,
            @Valid @RequestBody ProductForm form,HttpServletRequest request) {
        return ApiResponse.success(products.update(sessions.require(request),id,form));
    }
    @ResponseBody @PostMapping("/api/products/{id}/{action:off-shelf|republish|delete}")
    public ApiResponse<TradeStateService.ProductState> actionApi(@PathVariable long id,@PathVariable String action,
            @RequestBody(required=false) Map<String,Object> body,HttpServletRequest request) {
        if((body!=null && !body.isEmpty()) || request.getParameterMap().keySet().stream().anyMatch(key->!key.equals("_csrf")))
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
        return ApiResponse.success(act(sessions.require(request),id,action));
    }
    private TradeStateService.ProductState act(SessionUser actor,long id,String action) {
        return switch(action) {
            case "off-shelf" -> states.offShelf(actor,id);
            case "republish" -> states.republish(actor,id);
            case "delete" -> states.deleteProduct(actor,id);
            default -> throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
        };
    }
    @ResponseBody @GetMapping("/api/user/products")
    public ApiResponse<PageResult<ProductRepository.OwnProduct>> mineApi(
            @RequestParam(required=false) Integer page,HttpServletRequest request) {
        return ApiResponse.success(products.mine(sessions.require(request),page));
    }
    @ResponseBody @GetMapping("/api/products/{id}/images")
    public ApiResponse<List<String>> gallery(@PathVariable long id,HttpServletRequest request) {
        return ApiResponse.success(products.gallery(sessions.require(request),id));
    }
    private void formModel(Model model,SessionUser actor,ProductForm form,Long id) {
        model.addAttribute("pageTitle",id==null?"发布闲置":"修改商品");
        model.addAttribute("activeNav","center"); model.addAttribute("editing",id!=null);
        model.addAttribute("formAction",id==null?"/product/create":"/product/"+id+"/update");
        model.addAttribute("dictionaries",dictionaries.available());
        model.addAttribute("showContactReminder",id==null && profiles.needsContact(actor));
        var paths=new ArrayList<>(form.getImagePaths());
        if(form.getImagePath()!=null) paths.add(form.getImagePath());
        model.addAttribute("imagePreviews",images.previews(actor,paths,id));
    }
}
