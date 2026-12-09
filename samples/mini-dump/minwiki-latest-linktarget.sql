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
-- Table structure for table `linktarget`
--

DROP TABLE IF EXISTS `linktarget`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `linktarget` (
  `lt_id` bigint unsigned NOT NULL DEFAULT 0,
  `lt_namespace` int NOT NULL DEFAULT 0,
  `lt_title` varbinary(255) NOT NULL DEFAULT '',
  PRIMARY KEY (`lt_id`),
  UNIQUE KEY `lt_namespace_title` (`lt_namespace`,`lt_title`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `linktarget`
--

LOCK TABLES `linktarget` WRITE;
/*!40000 ALTER TABLE `linktarget` DISABLE KEYS */;
INSERT INTO `linktarget` VALUES (1,0,'O\'Brien'),(2,0,'Long_1'),(3,0,'He_said_\"hi\"'),(4,0,'Back\\slash'),(5,0,'Café'),(6,0,'東京'),(7,0,'Zoë'),(8,0,'Long_2'),(9,0,'Long_3'),(10,0,'Long_4'),(11,0,'Long_5'),(12,0,'Long_6'),(13,0,'Long_7'),(14,0,'Pair_Right'),(15,0,'Pair_Left'),(16,0,'Star_Wars'),(17,0,'Filler_02'),(18,0,'Filler_03'),(19,0,'Filler_04'),(20,0,'Filler_05'),(21,0,'Filler_06'),(22,0,'Filler_07'),(23,0,'Filler_08'),(24,0,'Filler_09'),(25,0,'Filler_10'),(26,0,'Filler_11'),(27,0,'Filler_12'),(28,0,'Filler_13'),(29,0,'Filler_14'),(30,0,'Filler_15'),(31,0,'Filler_16'),(32,0,'Filler_17'),(33,0,'Filler_18'),(34,0,'Filler_19'),(35,0,'Filler_20'),(36,0,'Filler_21'),(37,0,'Filler_22'),(38,0,'Filler_23'),(39,0,'Double_Redirect'),(40,0,'Red_Link_Missing'),(41,1,'Chain_Start'),(42,1,'Zoë'),(43,14,'Articles'),(44,2,'Someone'),(45,6,'Infobox'),(46,6,'Photo.png'),(47,0,'Simple_Redirect');
/*!40000 ALTER TABLE `linktarget` ENABLE KEYS */;
UNLOCK TABLES;
/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-01-01  0:00:00
