(() => {
    "use strict";
    const input = document.getElementById("product-file");
    const fields = document.getElementById("product-image-fields");
    const list = document.getElementById("product-image-list");
    const coverField = document.getElementById("product-image-cover");
    const openButton = document.getElementById("product-camera-open");
    const dialog = document.getElementById("product-camera-dialog");
    const video = document.getElementById("product-camera-video");
    const snapButton = document.getElementById("product-camera-snap");
    const closeButton = document.getElementById("product-camera-close");
    const status = document.getElementById("product-camera-status");
    const cameraStatus = document.getElementById("product-camera-dialog-status");
    if (!input || !fields || !list || !coverField || !openButton || !dialog || !window.CampusPhotoSelection) return;
    if (typeof DataTransfer !== "function") {
        status.textContent = "请使用新版Edge或Chrome进行追加、逐张移除和封面设置。当前可一次选择多张照片提交。";
        openButton.disabled = true;
        return;
    }
    const selection = new window.CampusPhotoSelection(
        Array.from(fields.querySelectorAll("[data-saved-image]")).map(element => element.value));
    let stream = null;
    let requestSerial = 0;

    function stopCamera() {
        requestSerial += 1;
        if (stream) stream.getTracks().forEach(track => track.stop());
        stream = null;
        video.srcObject = null;
        snapButton.disabled = true;
    }
    function closeCamera() {
        stopCamera();
        if (dialog.open) dialog.close();
    }
    function release(item) {
        if (item.url) URL.revokeObjectURL(item.url);
        item.url = null;
    }
    function sync() {
        const payload = selection.payload();
        fields.replaceChildren();
        for (const path of payload.paths) {
            const field = document.createElement("input");
            field.type = "hidden"; field.name = "imagePaths"; field.value = path;
            fields.append(field);
        }
        coverField.value = payload.cover;
        const transfer = new DataTransfer();
        for (const file of payload.files) transfer.items.add(file);
        input.files = transfer.files;
        input.setCustomValidity(selection.items.some(item => item.previewError)
            ? "有图片无法预览，请移除后重新选择" : "");
        openButton.disabled = selection.items.length >= selection.max;
    }
    function render() {
        sync();
        list.replaceChildren();
        for (const item of selection.items) {
            const card = document.createElement("article");
            card.className = "product-photo-card";
            const image = document.createElement("img");
            image.alt = item.file ? item.file.name : "已有商品照片";
            image.width = 240; image.height = 180;
            if (item.file && !item.url) item.url = URL.createObjectURL(item.file);
            if (!item.previewError) image.src = window.Campus.url(item.path || item.url);
            else image.alt = "图片无法预览，请移除后重新选择";
            image.addEventListener("error", () => {
                if (!selection.items.includes(item) || !image.isConnected
                    || (item.file && (!item.url || image.getAttribute("src") !== item.url))) return;
                item.previewError = true;
                input.setCustomValidity("有图片无法预览，请移除后重新选择");
                status.textContent = "有图片无法预览，请移除该张后重新选择。";
            });
            const title = document.createElement("p");
            title.textContent = item.file ? item.file.name : "已有照片";
            const actions = document.createElement("div");
            actions.className = "product-photo-actions";
            const cover = document.createElement("button");
            cover.type = "button"; cover.className = "button button-outline";
            cover.textContent = item.id === selection.cover ? "封面" : "设为封面";
            cover.setAttribute("aria-pressed", String(item.id === selection.cover));
            cover.addEventListener("click", () => {
                selection.setCover(item.id); render();
                status.textContent = "已更换封面，提交成功后生效。";
            });
            const remove = document.createElement("button");
            remove.type = "button"; remove.className = "button button-outline";
            remove.textContent = "移除这张";
            remove.addEventListener("click", () => {
                if (!window.confirm("确认仅移除这张照片？其余照片和已填内容会保留；编辑商品时提交成功后才生效。")) return;
                selection.remove(item.id); release(item); render();
                status.textContent = "已移除一张，还保留" + selection.items.length + "张。可继续追加照片。";
            });
            actions.append(cover, remove);
            card.append(image, title, actions);
            list.append(card);
        }
    }
    function addFiles(files) {
        try {
            const added = selection.addFiles(files);
            status.textContent = added ? "已追加" + added + "张，共" + selection.items.length + "张。" : "已选择过相同照片，未重复添加。";
        } catch (error) {
            status.textContent = error.message;
        }
        render();
    }
    input.addEventListener("change", () => {
        const chosen = Array.from(input.files || []);
        if (chosen.length) addFiles(chosen); else render();
    });

    function errorMessage(error) {
        if (error && error.name === "NotAllowedError") return "未获得相机权限，请允许浏览器使用相机，或继续从相册选图。";
        if (error && error.name === "NotFoundError") return "没有找到可用相机，请从相册选图。";
        if (error && error.name === "NotReadableError") return "相机可能被其他程序占用，请关闭占用程序后重试。";
        return "暂时无法打开相机，请从相册选图。";
    }
    openButton.addEventListener("click", async () => {
        if (selection.items.length >= selection.max) { status.textContent = "已有5张照片，请先移除一张。"; return; }
        if (!window.isSecureContext || !navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
            status.textContent = "拍照需要本机localhost地址或HTTPS网站，也可以从相册选图。";
            return;
        }
        if (typeof dialog.showModal !== "function" || typeof File !== "function") {
            status.textContent = "当前浏览器不支持直接拍照，请使用新版Edge或Chrome，或从相册选图。";
            return;
        }
        if (dialog.open) return;
        const serial = ++requestSerial;
        snapButton.disabled = true;
        cameraStatus.textContent = "等待相机授权，可随时取消。";
        dialog.showModal();
        try {
            const next = await navigator.mediaDevices.getUserMedia({
                audio: false,
                video: { facingMode: { ideal: "environment" }, width: { ideal: 1920 }, height: { ideal: 1080 } }
            });
            if (serial !== requestSerial || !dialog.open) { next.getTracks().forEach(track => track.stop()); return; }
            stream = next; video.srcObject = stream;
            await video.play();
            if (serial !== requestSerial || !dialog.open) return;
            snapButton.disabled = !(video.videoWidth > 0 && video.videoHeight > 0);
            cameraStatus.textContent = "拍摄后会追加到已有照片，不会覆盖其他照片。";
        } catch (error) {
            if (serial !== requestSerial) return;
            stopCamera(); cameraStatus.textContent = errorMessage(error);
        }
    });
    video.addEventListener("loadeddata", () => {
        if (dialog.open && stream) snapButton.disabled = !(video.videoWidth > 0 && video.videoHeight > 0);
    });
    snapButton.addEventListener("click", async () => {
        if (!stream || !dialog.open || video.videoWidth < 1 || video.videoHeight < 1) return;
        const serial = requestSerial;
        snapButton.disabled = true;
        cameraStatus.textContent = "正在处理照片…";
        const canvas = document.createElement("canvas");
        try {
            const scale = Math.min(1, 2048 / Math.max(video.videoWidth, video.videoHeight));
            canvas.width = Math.max(1, Math.round(video.videoWidth * scale));
            canvas.height = Math.max(1, Math.round(video.videoHeight * scale));
            const context = canvas.getContext("2d");
            if (!context) throw new Error("Canvas unavailable");
            context.drawImage(video, 0, 0, canvas.width, canvas.height);
            const blob = await new Promise(resolve => canvas.toBlob(resolve, "image/jpeg", 0.85));
            if (serial !== requestSerial || !dialog.open) return;
            if (!blob || blob.size < 1 || blob.size > 5 * 1024 * 1024 || blob.type !== "image/jpeg")
                throw new Error("Invalid camera image");
            addFiles([new File([blob], "商品照片-" + Date.now() + ".jpg", { type: "image/jpeg" })]);
            closeCamera();
        } catch (error) {
            if (serial !== requestSerial || !dialog.open) return;
            cameraStatus.textContent = "照片处理失败，请重拍或从相册选图。";
            snapButton.disabled = false;
        } finally { canvas.width = 0; canvas.height = 0; }
    });
    closeButton.addEventListener("click", closeCamera);
    dialog.addEventListener("cancel", event => { event.preventDefault(); closeCamera(); });
    dialog.addEventListener("close", () => { if (!dialog.open) stopCamera(); });
    input.form.addEventListener("submit", closeCamera);
    window.addEventListener("pagehide", () => { closeCamera(); selection.items.forEach(release); });
    window.addEventListener("pageshow", render);
    document.addEventListener("visibilitychange", () => { if (document.hidden) closeCamera(); });
    render();
})();
