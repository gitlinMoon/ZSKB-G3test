import java.nio.file.*;
import java.io.*;
import java.awt.image.BufferedImage;
import java.util.*;
import javax.imageio.ImageIO;
import javax.sql.DataSource;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.multipart.MultipartFile;
import org.apache.shiro.util.ThreadContext;
import org.mybatis.spring.SqlSessionTemplate;
import com.alibaba.fastjson2.*;
import com.ruoyi.RuoYiApplication;
import com.ruoyi.common.config.RuoYiConfig;
import com.ca.report.it.service.QcAttachmentService;
import com.ca.report.it.domain.QcAttachment;
import com.ca.report.it.controller.QcTaskController;

/** Real upload, authorization and inline response checks. SQL fixtures roll back; own files are removed. */
public class AttachmentPreviewProbe extends SubmissionVersionProbe {
    static final List<Path> createdFiles = new ArrayList<>();
    static QcAttachmentService attachments;
    static long uploadBytes(long taskId, String name, String mime, byte[] bytes) throws Exception {
        MultipartFile file=new MultipartFile() {
            public String getName(){return "file";}
            public String getOriginalFilename(){return name;}
            public String getContentType(){return mime;}
            public boolean isEmpty(){return bytes.length==0;}
            public long getSize(){return bytes.length;}
            public byte[] getBytes(){return bytes;}
            public InputStream getInputStream(){return new ByteArrayInputStream(bytes);}
            public void transferTo(File file)throws IOException{Files.write(file.toPath(),bytes);}
        };
        QcAttachment attachment=attachments.upload(file,"file",taskId);
        Path base=Path.of(RuoYiConfig.getProfile()).toAbsolutePath().normalize();
        String relative=attachment.getFilePath().substring("/profile/".length());
        Path path=base.resolve(relative).normalize();
        if(!path.startsWith(base))throw new IllegalStateException("Fixture path outside test profile");
        createdFiles.add(path);
        return attachment.getAttId();
    }
    static byte[] picture(String format)throws IOException {
        var bytes=new ByteArrayOutputStream();
        if(!ImageIO.write(new BufferedImage(2,2,BufferedImage.TYPE_INT_RGB),format,bytes))throw new IOException("Image writer unavailable: "+format);
        return bytes.toByteArray();
    }
    static String businessMessage(Check action)throws Exception {
        try { action.run();return ""; }
        catch(com.ruoyi.common.exception.ServiceException e) { return e.getMessage(); }
    }
    static class Response {
        final Map<String,String> headers=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        final ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        String mime;
        HttpServletResponse servlet() {
            ServletOutputStream output=new ServletOutputStream() {
                public boolean isReady(){return true;}
                public void setWriteListener(WriteListener listener){}
                public void write(int value){bytes.write(value);}
            };
            return (HttpServletResponse)java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{HttpServletResponse.class},(proxy,method,args)->{
                switch(method.getName()) {
                    case "setContentType": mime=(String)args[0];return null;
                    case "setHeader": headers.put((String)args[0],(String)args[1]);return null;
                    case "getOutputStream": return output;
                    default: return method.getReturnType()==boolean.class?false:method.getReturnType()==int.class?0:null;
                }
            });
        }
    }
    public static void main(String[] args)throws Exception {
        Path root=Path.of("").toAbsolutePath();String database="ca_report_verify_20261202_closeout_v2";
        String password=Files.readAllLines(root.resolve(".local/mysql-client.cnf")).stream().filter(s->s.startsWith("password=")).findFirst().orElseThrow().substring(9);
        try {
            context=new SpringApplication(RuoYiApplication.class).run("--spring.profiles.active=druid,local","--spring.config.additional-location=optional:file:./.local/","--server.port=0","--spring.quartz.auto-startup=false","--ruoyi.profile="+root.resolve(".local/verify-uploads"),"--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/"+database+"?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8","--spring.datasource.druid.master.password="+password);
            db=new JdbcTemplate(context.getBean(DataSource.class));if(!database.equals(text("select database()")))throw new IllegalStateException("Wrong DB");
            org=number("select org_id from qc_it_org where org_code='CA011'");filler=number("select user_id from sys_user where login_name='verify_a_filler'");admin=number("select user_id from sys_user where login_name='qc_local_admin'");
            long otherFiller=number("select user_id from sys_user where login_name='verify_a_other'"),foreignFiller=number("select user_id from sys_user where login_name='verify_b_filler'");
            long count=number("select count(*) from qc_it_task"),subCount=number("select count(*) from qc_it_submission"),attCount=number("select count(*) from qc_it_attachment");
            attachments=context.getBean(QcAttachmentService.class);var controller=context.getBean(QcTaskController.class);
            user(filler);new TransactionTemplate(context.getBean(PlatformTransactionManager.class)).executeWithoutResult(tx->{try {
                long taskId=task("preview",20,"RQJS");
                check("P00c MIME column accommodates complete Office types",()->number("select character_maximum_length from information_schema.columns where table_schema=database() and table_name='qc_it_attachment' and column_name='mime'")>=255);
                for(String format:List.of("xlsx","docx","pptx")) {
                    var officeBytes=new ByteArrayOutputStream();String officeMime;
                    if("xlsx".equals(format)) {
                        try(var book=new org.apache.poi.xssf.usermodel.XSSFWorkbook()){book.createSheet("填报材料").createRow(0).createCell(0).setCellValue("实际Excel上传验证");book.write(officeBytes);}
                        officeMime="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
                    } else if("docx".equals(format)) {
                        try(var document=new org.apache.poi.xwpf.usermodel.XWPFDocument()){document.createParagraph().createRun().setText("实际Word上传验证");document.write(officeBytes);}
                        officeMime="application/vnd.openxmlformats-officedocument.wordprocessingml.document";
                    } else {
                        try(var deck=new org.apache.poi.xslf.usermodel.XMLSlideShow()){deck.createSlide();deck.write(officeBytes);}
                        officeMime="application/vnd.openxmlformats-officedocument.presentationml.presentation";
                    }
                    byte[] payload=officeBytes.toByteArray();long officeId=uploadBytes(taskId,"真实材料."+format,officeMime,payload);
                    var officeResponse=new Response();controller.download(officeId,officeResponse.servlet());
                    check("P00d real "+format+" stores full MIME and downloads original bytes",()->officeMime.equals(text("select mime from qc_it_attachment where att_id=?",officeId))&&officeMime.equals(officeResponse.mime)&&Arrays.equals(payload,officeResponse.bytes.toByteArray()));
                }
                long beforeInvalid=number("select count(*) from qc_it_attachment");
                check("P00 Markdown and SQL reject with readable business message and no record",()->businessMessage(()->{uploadBytes(taskId,"说明.md","text/markdown",new byte[]{1});return true;}).contains("不支持该文件格式")&&businessMessage(()->{uploadBytes(taskId,"1130.sql","text/plain",new byte[]{1});return true;}).contains("pdf")&&beforeInvalid==number("select count(*) from qc_it_attachment"));
                check("P00b overlong file name gives readable business message",()->businessMessage(()->{uploadBytes(taskId,"a".repeat(101)+".txt","text/plain",new byte[]{1});return true;}).contains("文件名过长")&&beforeInvalid==number("select count(*) from qc_it_attachment"));
                byte[] png=picture("png");long pngId=uploadBytes(taskId,"审核图片.png","text/html",png);
                check("P01 real PNG ignores supplied HTML MIME",()->"image/png".equals(attachments.resolveForPreview(pngId).contentType()));
                for(String format:List.of("jpeg","gif","bmp")) {
                    long id=uploadBytes(taskId,"审核图片."+format,"application/octet-stream",picture(format));
                    check("P02 "+format+" image can be previewed",()->("image/"+format).equals(attachments.resolveForPreview(id).contentType()));
                }
                byte[] pdf="%PDF-1.4\n1 0 obj\n<< /Type /Catalog >>\nendobj\ntrailer\n<< /Root 1 0 R >>\n%%EOF\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
                long pdfId=uploadBytes(taskId,"审核文档.PDF","text/html",pdf);
                check("P03 PDF chooses fixed application PDF type",()->"application/pdf".equals(attachments.resolveForPreview(pdfId).contentType()));
                long txt=uploadBytes(taskId,"说明.txt","text/plain","plain text".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                check("P04 unsupported text remains downloadable without inline preview",()->attachments.resolveForDownload(txt)!=null&&denied(()->{attachments.resolveForPreview(txt);return true;}));
                byte[] html="<html><script>alert(1)</script></html>".getBytes(java.nio.charset.StandardCharsets.UTF_8);
                long fakePng=uploadBytes(taskId,"伪造.png","image/png",html),fakePdf=uploadBytes(taskId,"伪造.pdf","application/pdf",html),mismatch=uploadBytes(taskId,"错误类型.jpg","image/jpeg",png);
                check("P05 renamed HTML and mismatched image types refused",()->denied(()->{attachments.resolveForPreview(fakePng);return true;})&&denied(()->{attachments.resolveForPreview(fakePdf);return true;})&&denied(()->{attachments.resolveForPreview(mismatch);return true;}));
                long missing=uploadBytes(taskId,"已移走.png","image/png",png);Files.delete(createdFiles.getLast());
                check("P06 missing physical file gives business error",()->denied(()->{attachments.resolveForPreview(missing);return true;})&&denied(()->{attachments.resolveForPreview(-1L);return true;}));
                var response=new Response();controller.preview(pngId,response.servlet());
                check("P07 inline response keeps actual bytes and trusted media type",()->"image/png".equals(response.mime)&&Arrays.equals(png,response.bytes.toByteArray())&&response.headers.get("Content-Disposition").startsWith("inline;")&&response.headers.get("Content-Disposition").contains("filename*=utf-8''"));
                check("P08 preview is not cached or MIME sniffed",()->"nosniff".equals(response.headers.get("X-Content-Type-Options"))&&response.headers.get("Cache-Control").contains("no-store")&&"SAMEORIGIN".equals(response.headers.get("X-Frame-Options")));
                var originalDownload=new Response();controller.download(pngId,originalDownload.servlet());
                check("P09 existing download route still uses attachment",()->originalDownload.headers.get("Content-Disposition").startsWith("attachment;")&&Arrays.equals(png,originalDownload.bytes.toByteArray()));
                user(otherFiller);check("P10 same institution unassigned filler cannot preview",()->denied(()->{attachments.resolveForPreview(pngId);return true;}));
                user(foreignFiller);check("P11 foreign institution cannot preview",()->denied(()->{attachments.resolveForPreview(pngId);return true;}));
                user(admin);check("P12 admin cannot preview someone else's unsubmitted upload",()->denied(()->{attachments.resolveForPreview(pngId);return true;}));
                db.update("insert into qc_it_submission(task_id,form_version,values_json,status,submitted_by,submit_source,version_no) values(?,1,'{}','待复核',?,'pc',1)",taskId,filler);
                long sub=number("select sub_id from qc_it_submission where task_id=?",taskId);
                db.update("update qc_it_attachment set biz_id=? where task_id=?",sub,taskId);
                context.getBean(SqlSessionTemplate.class).clearCache();
                check("P13 administrator can preview submitted attachment",()->"image/png".equals(attachments.resolveForPreview(pngId).contentType()));
                var pdfResponse=new Response();controller.preview(pdfId,pdfResponse.servlet());
                check("P14 PDF response streams bytes as inline application PDF",()->"application/pdf".equals(pdfResponse.mime)&&Arrays.equals(pdf,pdfResponse.bytes.toByteArray())&&pdfResponse.headers.get("Content-Disposition").startsWith("inline;"));
            }catch(Exception e){throw new RuntimeException(e);}finally{tx.setRollbackOnly();}});
            check("P15 task submission and attachment fixture records roll back",()->count==number("select count(*) from qc_it_task")&&subCount==number("select count(*) from qc_it_submission")&&attCount==number("select count(*) from qc_it_attachment"));
        }finally {
            for(Path path:createdFiles)Files.deleteIfExists(path);
            Files.writeString(root.resolve(".local/attachment-preview-results-20261203.json"),results.toJSONString(JSONWriter.Feature.PrettyFormat));
            ThreadContext.unbindSubject();if(context!=null)context.close();
        }
        System.out.println("SUMMARY "+results.size()+" attachment preview checks passed");
    }
}
