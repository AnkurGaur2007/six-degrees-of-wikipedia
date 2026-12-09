-- MySQL dump 10.13  Distrib 8.0.36, for Linux (x86_64)
--
-- Host: localhost    Database: minwiki
-- ------------------------------------------------------
-- Server version	8.0.36

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;

--
-- Table structure for table `pagelinks`
--

DROP TABLE IF EXISTS `pagelinks`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `pagelinks` (
  `pl_from` int unsigned NOT NULL DEFAULT 0,
  `pl_namespace` int NOT NULL DEFAULT 0,
  `pl_title` varbinary(255) NOT NULL DEFAULT '',
  `pl_from_namespace` int NOT NULL DEFAULT 0,
  PRIMARY KEY (`pl_from`,`pl_namespace`,`pl_title`),
  KEY `pl_namespace_title` (`pl_namespace`,`pl_title`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `pagelinks`
--

LOCK TABLES `pagelinks` WRITE;
/*!40000 ALTER TABLE `pagelinks` DISABLE KEYS */;
INSERT INTO `pagelinks` VALUES (1,0,'O\'Brien',0),(1,0,'Long_1',0),(2,0,'He_said_\"hi\"',0),(3,0,'Back\\slash',0),(4,0,'Café',0),(5,0,'東京',0),(6,0,'Zoë',0),(8,0,'Long_2',0),(9,0,'Long_3',0),(10,0,'Long_4',0),(11,0,'Long_5',0),(12,0,'Long_6',0),(13,0,'Long_7',0),(14,0,'Zoë',0),(15,0,'Pair_Right',0),(16,0,'Pair_Left',0),(2,0,'Star_Wars',0),(2,0,'Filler_02',0),(2,0,'Filler_03',0),(2,0,'Filler_04',0),(2,0,'Filler_05',0),(2,0,'Filler_06',0),(2,0,'Filler_07',0),(2,0,'Filler_08',0),(2,0,'Filler_09',0),(2,0,'Filler_10',0),(2,0,'Filler_11',0),(2,0,'Filler_12',0),(2,0,'Filler_13',0),(2,0,'Filler_14',0),(2,0,'Filler_15',0),(2,0,'Filler_16',0),(2,0,'Filler_17',0),(2,0,'Filler_18',0),(2,0,'Filler_19',0),(2,0,'Filler_20',0),(2,0,'Filler_21',0),(2,0,'Filler_22',0),(2,0,'Filler_23',0),(40,0,'Simple_Redirect',0),(1,0,'O\'Brien',0),(3,0,'He_said_\"hi\"',0),(5,0,'Red_Link_Missing',0),(44,0,'O\'Brien',1),(46,0,'Café',14),(47,0,'Back\\slash',2),(48,0,'Café',6),(49,0,'東京',6),(41,0,'Back\\slash',0),(3,1,'Zoë',0);
INSERT INTO `pagelinks` VALUES (1,14,'Articles',0),(2,2,'Someone',0),(4,6,'Infobox',0),(5,6,'Photo.png',0);
/*!40000 ALTER TABLE `pagelinks` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-01-01  0:00:00
