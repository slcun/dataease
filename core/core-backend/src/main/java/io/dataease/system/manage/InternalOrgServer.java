package io.dataease.system.manage;

import io.dataease.api.permissions.org.vo.MountedVO;
import io.dataease.api.permissions.org.vo.OrgDetailVO;
import io.dataease.api.permissions.org.vo.OrgPageVO;
import io.dataease.exception.DEException;
import io.dataease.model.KeywordRequest;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 内部版本只保留一个默认组织，注册为 orgServer 后社区替补自动失效。 */
@RestController("orgServer")
@RequestMapping("/org")
public class InternalOrgServer {

    @GetMapping("/page/tree")
    public List<OrgPageVO> tree() {
        OrgPageVO org = new OrgPageVO();
        org.setId(1L);
        org.setName("默认组织");
        org.setCreateTime(0L);
        org.setReadOnly(true);
        return new ArrayList<>(Collections.singletonList(org));
    }

    @PostMapping("/page/create")
    public void create(@RequestBody OrgDetailVO request) {
        DEException.throwException("内部版本暂不支持新增组织");
    }

    @PostMapping("/page/edit")
    public void edit(@RequestBody OrgDetailVO request) {
        DEException.throwException("内部版本暂不支持修改组织");
    }

    @PostMapping("/page/delete/{id}")
    public void delete(@PathVariable Long id) {
        DEException.throwException("内部版本暂不支持删除组织");
    }

    @PostMapping("/mounted")
    public List<MountedVO> mounted(@RequestBody(required = false) KeywordRequest request) {
        MountedVO vo = new MountedVO();
        vo.setId(1L);
        vo.setName("默认组织");
        vo.setReadOnly(true);
        return new ArrayList<>(Collections.singletonList(vo));
    }
}
