package com.campus.market.module.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public class ProfileForm {
    @NotBlank(message = "请输入昵称")
    @Size(max = 40, message = "昵称不能超过 40 个字符")
    @Pattern(regexp = "[^\\p{Cntrl}]*", message = "昵称不能含控制字符")
    private String nickname;
    @Size(max = 120, message = "联系方式不能超过 120 个字符")
    @Pattern(regexp = "[^\\p{Cntrl}]*", message = "联系方式不能含控制字符")
    private String contact;

    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname == null ? null : nickname.strip(); }
    public String getContact() { return contact; }
    public void setContact(String contact) { this.contact = contact == null ? null : contact.strip(); }
}
