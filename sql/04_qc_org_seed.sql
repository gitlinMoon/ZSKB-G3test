SET NAMES utf8mb4;

-- Department rows 102-151 match the production organizations below. Root department 100 is seeded by 03_qc_v3_seed.sql.

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!40101 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;

LOCK TABLES `sys_dept` WRITE;
/*!40000 ALTER TABLE `sys_dept` DISABLE KEYS */;
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (102,100,'0,100','上海顾连医疗科技有限公司',2,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (103,100,'0,100','浙江顾连医药有限公司',3,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (104,100,'0,100','上海颐和医院管理有限公司',4,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (105,100,'0,100','成都顾连资产管理有限公司',5,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (106,100,'0,100','成都市顾连社会工作服务中心',6,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (107,100,'0,100','成都顾连职业技能培训学校有限公司',7,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (108,100,'0,100','成都顾连养老服务有限公司',8,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (109,100,'0,100','成都顾连锦宸康复医院有限公司',9,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (110,100,'0,100','成都天府新区顾连禾泰康复医院有限公司',10,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (111,100,'0,100','成都老年康疗院',11,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (112,100,'0,100','成都期颐花养老服务有限公司',12,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (113,100,'0,100','成都天府新区禾养顾连老年病医院有限公司',13,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (114,100,'0,100','杭州顾连上塘医院有限公司',14,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (115,100,'0,100','杭州顾连玺桥康复医院有限公司',15,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (116,100,'0,100','杭州顾连通济医院有限公司',16,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (117,100,'0,100','金华顾连金帆康复医院有限公司',17,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (118,100,'0,100','金华顾连金帆康养服务有限公司',18,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (119,100,'0,100','温州瓯海顾连医院有限公司',19,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (120,100,'0,100','无锡顾连医院有限公司',20,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (121,100,'0,100','上海恩康医疗管理有限公司',21,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (122,100,'0,100','湖南顾连医疗产业投资有限公司',22,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (123,100,'0,100','湖南博爱医疗产业有限公司',23,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (124,100,'0,100','湖南湘雅博爱康复医院有限公司（湘龙院区）',24,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (125,100,'0,100','湖南常德顾连康复医院有限公司',25,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (126,100,'0,100','湖南湘西自治州顾连康复医院有限公司',26,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (127,100,'0,100','成都顾连芒果科技有限公司',27,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (128,100,'0,100','湖南湘雅博爱康复医院有限公司（福源院区）',28,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (129,100,'0,100','上海顾甬医院管理有限公司',29,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (130,100,'0,100','湖南顾湘健康管理有限公司',30,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (131,100,'0,100','湖南至臻健康产业合伙企业（有限合伙）',31,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (132,100,'0,100','湖南至善健康产业合伙企业（有限合伙）',32,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (133,100,'0,100','湖南至美健康产业合伙企业（有限合伙）',33,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (134,100,'0,100','湖南凯盛美健康产业投资有限公司',34,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (135,100,'0,100','青岛和睦家医院',35,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (136,100,'0,100','宁波顾连方桥康复医院有限公司',36,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (137,100,'0,100','成都顾连照护信息技术有限公司',37,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (138,100,'0,100','杭州顾连康复医院有限公司',38,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (139,100,'0,100','杭州顾连医院管理有限公司',39,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (140,100,'0,100','福州顾连康复医院有限公司',40,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (141,100,'0,100','徐州项目',41,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (142,100,'0,100','南京项目',42,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (143,100,'0,100','SPV（合并组织）',43,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (144,100,'0,100','宿迁锡路管理咨询合伙企业（有限合伙）',44,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (145,100,'0,100','宿迁锡带管理咨询合伙企业（有限合伙）',45,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (146,100,'0,100','绵阳顾连康复医院有限公司',46,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (147,100,'0,100','成都顾连天辰老年病医院有限公司',47,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (148,100,'0,100','宁波海曙顾连康复医院有限公司',48,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (149,100,'0,100','杭州康祥医院有限公司',49,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (150,100,'0,100','湖南衡阳顾连儿童康复医院有限公司',50,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
INSERT IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`) VALUES (151,100,'0,100','武汉顾连康复医院有限公司',51,NULL,NULL,NULL,'0','0','init','2026-11-30 15:35:05','',NULL);
/*!40000 ALTER TABLE `sys_dept` ENABLE KEYS */;
UNLOCK TABLES;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;


INSERT IGNORE INTO qc_it_org (`org_id`,`dept_id`,`org_code`,`org_name`,`leader_id`,`status`,`create_time`,`update_time`) VALUES
  (51,102,'CA001','上海顾连医疗科技有限公司',NULL,'1','2026-11-30 15:35:05.000000','2026-11-30 20:34:48.000000'),
  (52,103,'CA003','浙江顾连医药有限公司',NULL,'1','2026-11-30 15:35:05.000000',NULL),
  (53,104,'CA004','上海颐和医院管理有限公司',NULL,'1','2026-11-30 15:35:05.000000',NULL),
  (54,105,'CA005','成都顾连资产管理有限公司',NULL,'1','2026-11-30 15:35:05.000000',NULL),
  (55,106,'CA006','成都市顾连社会工作服务中心',NULL,'1','2026-11-30 15:35:05.000000',NULL),
  (56,107,'CA007','成都顾连职业技能培训学校有限公司',NULL,'1','2026-11-30 15:35:05.000000',NULL),
  (57,108,'CA008','成都顾连养老服务有限公司',NULL,'1','2026-11-30 15:35:05.000000',NULL),
  (58,109,'CA010','成都顾连锦宸康复医院有限公司',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (59,110,'CA011','成都天府新区顾连禾泰康复医院有限公司',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (60,111,'CA013','成都老年康疗院',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (61,112,'CA014','成都期颐花养老服务有限公司',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (62,113,'CA016','成都天府新区禾养顾连老年病医院有限公司',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (63,114,'CA017','杭州顾连上塘医院有限公司',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (64,115,'CA018','杭州顾连玺桥康复医院有限公司',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (65,116,'CA019','杭州顾连通济医院有限公司',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (66,117,'CA021','金华顾连金帆康复医院有限公司',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (67,118,'CA022','金华顾连金帆康养服务有限公司',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (68,119,'CA023','温州瓯海顾连医院有限公司',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (69,120,'CA024','无锡顾连医院有限公司',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (70,121,'CA026','上海恩康医疗管理有限公司',NULL,'1','2026-11-30 15:35:05.000000',NULL),
  (71,122,'CA027','湖南顾连医疗产业投资有限公司',NULL,'1','2026-11-30 15:35:05.000000',NULL),
  (72,123,'CA028','湖南博爱医疗产业有限公司',NULL,'1','2026-11-30 15:35:05.000000',NULL),
  (73,124,'CA029','湖南湘雅博爱康复医院有限公司（湘龙院区）',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (74,125,'CA030','湖南常德顾连康复医院有限公司',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (75,126,'CA032','湖南湘西自治州顾连康复医院有限公司',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (76,127,'CA034','成都顾连芒果科技有限公司',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (77,128,'CA041','湖南湘雅博爱康复医院有限公司（福源院区）',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (78,129,'CA042','上海顾甬医院管理有限公司',NULL,'1','2026-11-30 15:35:05.000000',NULL),
  (79,130,'CA044','湖南顾湘健康管理有限公司',NULL,'1','2026-11-30 15:35:05.000000',NULL),
  (80,131,'CA045','湖南至臻健康产业合伙企业（有限合伙）',NULL,'1','2026-11-30 15:35:05.000000',NULL),
  (81,132,'CA046','湖南至善健康产业合伙企业（有限合伙）',NULL,'1','2026-11-30 15:35:05.000000',NULL),
  (82,133,'CA047','湖南至美健康产业合伙企业（有限合伙）',NULL,'1','2026-11-30 15:35:05.000000',NULL),
  (83,134,'CA048','湖南凯盛美健康产业投资有限公司',NULL,'1','2026-11-30 15:35:05.000000',NULL),
  (84,135,'CA089','青岛和睦家医院',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (85,136,'CA090','宁波顾连方桥康复医院有限公司',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (86,137,'CA091','成都顾连照护信息技术有限公司',NULL,'1','2026-11-30 15:35:05.000000',NULL),
  (87,138,'CA098','杭州顾连康复医院有限公司',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (88,139,'CA108','杭州顾连医院管理有限公司',NULL,'1','2026-11-30 15:35:05.000000',NULL),
  (89,140,'CA130','福州顾连康复医院有限公司',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (90,141,'CA131','徐州项目',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (91,142,'CA134','南京项目',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (92,143,'CA999','SPV（合并组织）',NULL,'1','2026-11-30 15:35:05.000000',NULL),
  (93,144,'CA074','宿迁锡路管理咨询合伙企业（有限合伙）',NULL,'1','2026-11-30 15:35:05.000000',NULL),
  (94,145,'CA075','宿迁锡带管理咨询合伙企业（有限合伙）',NULL,'1','2026-11-30 15:35:05.000000',NULL),
  (95,146,'CA012','绵阳顾连康复医院有限公司',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (96,147,'CA015','成都顾连天辰老年病医院有限公司',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (97,148,'CA020','宁波海曙顾连康复医院有限公司',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (98,149,'CA025','杭州康祥医院有限公司',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (99,150,'CA031','湖南衡阳顾连儿童康复医院有限公司',NULL,'0','2026-11-30 15:35:05.000000',NULL),
  (100,151,'CA033','武汉顾连康复医院有限公司',NULL,'0','2026-11-30 15:35:05.000000',NULL);
