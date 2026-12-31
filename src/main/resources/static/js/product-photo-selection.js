((root) => {
    "use strict";
    class PhotoSelection {
        constructor(paths = [], max = 5) {
            this.max = max;
            this.serial = 0;
            this.items = paths.map(path => ({ id: ++this.serial, path, file: null, url: null }));
            this.cover = this.items.length ? this.items[0].id : null;
        }
        addFiles(files) {
            const next = [];
            const key = file => [file.name, file.size, file.lastModified, file.type].join("/");
            const known = new Set(this.items.filter(item => item.file).map(item => key(item.file)));
            for (const file of files) {
                if (!["image/png", "image/jpeg"].includes(file.type) || !/\.(png|jpe?g)$/i.test(file.name))
                    throw new Error("请选择PNG或JPEG图片");
                if (file.size < 1 || file.size > 5 * 1024 * 1024) throw new Error("每张图片须大于0且不超过5MB");
                if (!known.has(key(file))) { known.add(key(file)); next.push(file); }
            }
            if (this.items.length + next.length > this.max) throw new Error("每件商品最多5张图片，本次选择未加入");
            for (const file of next) this.items.push({ id: ++this.serial, file, path: null, url: null });
            if (this.cover === null && this.items.length) this.cover = this.items[0].id;
            return next.length;
        }
        remove(id) {
            const index = this.items.findIndex(item => item.id === id);
            if (index < 0) return null;
            const [removed] = this.items.splice(index, 1);
            if (id === this.cover) this.cover = this.items.length ? this.items[0].id : null;
            return removed;
        }
        setCover(id) {
            if (!this.items.some(item => item.id === id)) return;
            this.cover = id;
        }
        payload() {
            const saved = this.items.filter(item => item.path);
            const fresh = this.items.filter(item => item.file);
            const cover = this.items.find(item => item.id === this.cover);
            return {
                paths: saved.map(item => item.path),
                files: fresh.map(item => item.file),
                cover: !cover ? "" : cover.path ? "path:" + cover.path : "file:" + fresh.indexOf(cover)
            };
        }
    }
    if (typeof module !== "undefined" && module.exports) module.exports = PhotoSelection;
    else root.CampusPhotoSelection = PhotoSelection;
})(typeof window !== "undefined" ? window : globalThis);
