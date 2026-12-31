package com.campus.market.module.user.dto;

import java.util.Objects;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import com.campus.market.module.user.validation.AccountNames;
import com.campus.market.module.user.validation.ValidPassword;

public class RegisterForm {
    @NotBlank(message = "请输入账号")
    @Pattern(regexp = "[a-z0-9_]{4,40}", message = "账号须为 4—40 位字母、数字或下划线")
    private String account;
    @ValidPassword
    private String password;
    @NotBlank(message = "请再次输入密码")
    private String confirmPassword;
    @NotBlank(message = "请输入昵称")
    @Size(max = 40, message = "昵称不能超过 40 个字符")
    @Pattern(regexp = "[^\\p{Cntrl}]*", message = "昵称不能含控制字符")
    private String nickname;
    @Size(max = 120, message = "联系方式不能超过 120 个字符")
    @Pattern(regexp = "[^\\p{Cntrl}]*", message = "联系方式不能含控制字符")
    private String contact;

    @AssertTrue(message = "两次输入的密码不一致")
    public boolean isPasswordsMatch() { return Objects.equals(password, confirmPassword); }
    public String getAccount() { return account; }
    public void setAccount(String account) { this.account = AccountNames.normalize(account); }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public String getConfirmPassword() { return confirmPassword; }
    public void setConfirmPassword(String confirmPassword) { this.confirmPassword = confirmPassword; }
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname == null ? null : nickname.strip(); }
    public String getContact() { return contact; }
    public void setContact(String contact) { this.contact = contact == null ? null : contact.strip(); }
    public void clearSecrets() { password = null; confirmPassword = null; }
}
