package com.campus.market.module.user.dto;

import java.util.Objects;
import jakarta.validation.constraints.*;
import com.campus.market.module.user.validation.*;

public class RecoveryForm {
    @NotBlank @Pattern(regexp="[a-z0-9_]{4,40}",message="账号格式不正确")
    private String account;
    @NotBlank(message="请输入恢复码")
    @Pattern(regexp="[A-Za-z0-9_-]{43}",message="恢复码须为完整的 43 位字符")
    private String recoveryCode;
    @ValidPassword private String password;
    @NotBlank(message="请再次输入新密码") private String confirmPassword;
    @AssertTrue(message="两次输入的密码不一致")
    public boolean isPasswordsMatch() { return Objects.equals(password,confirmPassword); }
    public String getAccount() { return account; }
    public void setAccount(String value) { account=AccountNames.normalize(value); }
    public String getRecoveryCode() { return recoveryCode; }
    public void setRecoveryCode(String value) { recoveryCode=value==null ? null : value.strip(); }
    public String getPassword() { return password; }
    public void setPassword(String value) { password=value; }
    public String getConfirmPassword() { return confirmPassword; }
    public void setConfirmPassword(String value) { confirmPassword=value; }
    public void clearSecrets() { recoveryCode=null; password=null; confirmPassword=null; }
}
