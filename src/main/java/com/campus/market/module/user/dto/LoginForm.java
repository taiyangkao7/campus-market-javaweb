package com.campus.market.module.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import com.campus.market.module.user.validation.AccountNames;
import com.campus.market.module.user.validation.ValidPassword;

public class LoginForm {
    @NotBlank(message = "请输入账号")
    @Pattern(regexp = "[a-z0-9_]{4,40}", message = "账号须为 4—40 位字母、数字或下划线")
    private String account;
    @ValidPassword
    private String password;

    public String getAccount() { return account; }
    public void setAccount(String account) { this.account = AccountNames.normalize(account); }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public void clearSecrets() { password = null; }
}
