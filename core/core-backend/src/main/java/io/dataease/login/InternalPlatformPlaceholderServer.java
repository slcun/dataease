package io.dataease.login;

import io.dataease.api.lark.api.LarkApi;
import io.dataease.api.lark.api.LarksuiteApi;
import io.dataease.api.lark.dto.LarkEnableEditor;
import io.dataease.api.lark.dto.LarkSettingCreator;
import io.dataease.api.lark.dto.LarkTokenRequest;
import io.dataease.api.lark.vo.LarkGroupVO;
import io.dataease.api.lark.vo.LarkInfoVO;
import io.dataease.api.wecom.api.WecomApi;
import io.dataease.api.wecom.dto.WecomCreator;
import io.dataease.api.wecom.dto.WecomEnableEditor;
import io.dataease.api.wecom.dto.WecomTokenRequest;
import io.dataease.api.wecom.vo.WecomInfoVO;
import io.dataease.exception.DEException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** 平台对接页会同时加载飞书/企微卡片，这里提供最小占位实现，避免页面报 70002。 */
@RestController
@ConditionalOnMissingBean({LarkApi.class, LarksuiteApi.class, WecomApi.class})
public class InternalPlatformPlaceholderServer {

    @GetMapping({"/lark/info", "/lark/qrinfo", "/larksuite/info", "/larksuite/qrinfo"})
    public LarkInfoVO larkInfo() {
        LarkInfoVO vo = new LarkInfoVO();
        vo.setEnable(false);
        vo.setValid(false);
        return vo;
    }

    @GetMapping({"/lark/getGroup", "/larksuite/getGroup"})
    public LarkGroupVO larkGroup() {
        LarkGroupVO vo = new LarkGroupVO();
        vo.setValid(false);
        return vo;
    }

    @PostMapping({"/lark/create", "/larksuite/create"})
    public void larkCreate(@RequestBody LarkSettingCreator creator) {
        unsupported();
    }

    @PostMapping({"/lark/switchEnable", "/larksuite/switchEnable"})
    public void larkSwitch(@RequestBody LarkEnableEditor editor) {
        unsupported();
    }

    @PostMapping({"/lark/validate", "/larksuite/validate"})
    public void larkValidate(@RequestBody LarkSettingCreator creator) {
        unsupported();
    }

    @PostMapping({"/lark/token", "/larksuite/token"})
    public String larkToken(@RequestBody LarkTokenRequest request) {
        unsupported();
        return null;
    }

    @PostMapping({"/lark/bind", "/larksuite/bind"})
    public void larkBind(@RequestBody LarkTokenRequest request) {
        unsupported();
    }

    @GetMapping({"/wecom/info", "/wecom/qrinfo"})
    public WecomInfoVO wecomInfo() {
        WecomInfoVO vo = new WecomInfoVO();
        vo.setEnable(false);
        vo.setValid(false);
        return vo;
    }

    @PostMapping("/wecom/create")
    public void wecomCreate(@RequestBody WecomCreator creator) {
        unsupported();
    }

    @PostMapping("/wecom/switchEnable")
    public void wecomSwitch(@RequestBody WecomEnableEditor editor) {
        unsupported();
    }

    @PostMapping("/wecom/validate")
    public void wecomValidate(@RequestBody WecomCreator creator) {
        unsupported();
    }

    @PostMapping("/wecom/token")
    public String wecomToken(@RequestBody WecomTokenRequest request) {
        unsupported();
        return null;
    }

    @PostMapping("/wecom/bind")
    public void wecomBind(@RequestBody WecomTokenRequest request) {
        unsupported();
    }

    private void unsupported() {
        DEException.throwException("内部版本暂不支持该平台登录方式");
    }
}
