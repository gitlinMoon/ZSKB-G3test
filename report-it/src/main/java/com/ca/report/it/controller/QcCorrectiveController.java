package com.ca.report.it.controller;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.*;
import com.ca.report.it.service.QcCorrectiveService;

/** New source-generated obligations. Legacy manual ledgers are not silently adopted or erased. */
@Controller
@RequestMapping("/qc/corrective")
public class QcCorrectiveController {
 @Autowired private QcCorrectiveService corrective;
 @GetMapping
 public String list(@RequestParam(defaultValue="2026") int year,ModelMap model) {
  model.addAttribute("year",year);model.addAttribute("obligations",corrective.obligations(year));return "qc/corrective/list";
 }
}
