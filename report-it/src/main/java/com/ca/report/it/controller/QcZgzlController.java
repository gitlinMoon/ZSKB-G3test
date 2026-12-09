package com.ca.report.it.controller;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import com.ca.report.it.service.QcScopeService;

@Controller
public class QcZgzlController
{
    @Autowired private QcScopeService scope;

    // Preserve the navigation URL used by existing system menus.
    @GetMapping("/qc/zgzl")
    public String corrective()
    {
        scope.checkNonReviewAccess();
        return "redirect:/qc/corrective";
    }
}
