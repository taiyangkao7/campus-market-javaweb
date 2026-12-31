package com.campus.market.module.user.dto;
import com.campus.market.module.user.validation.ValidPassword;

public class RecoveryIssueForm {
    @ValidPassword private String password;
    public String getPassword() { return password; }
    public void setPassword(String value) { password=value; }
    public void clearSecrets() { password=null; }
}
