package hk.nextbus.data

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import java.io.File
import org.junit.jupiter.api.Assumptions.assumeTrue

/** A tiny dataset around the recorded boards, in the emitter's own schema. */
internal object TestDataset {
    const val KMB = "KMB:3ECEF3B735084236"
    const val KMB_ALIAS = "KMB:ALIAS"
    const val CTB = "CTB:002294"
    const val GMB = "GMB:20001207"

    fun store(dir: File) = StaticStore(BundledSQLiteDriver(), build(dir).path)

    fun build(dir: File): File {
        val file = File(dir, "nextbus.db")
        val schema = File(System.getProperty("nextbus.emitter")).readText()
            .substringAfter("const SCHEMA = `").substringBefore("`")
        val db = BundledSQLiteDriver().open(file.path)
        schema.split(";").filter { it.isNotBlank() }.forEach { db.execSQL(it) }
        db.execSQL("PRAGMA user_version = 2")
        db.execSQL("INSERT INTO meta VALUES ('build_hash','b'),('source_hash','s'),('built_at','t')")

        // One place of three operators, and a lone pole 200 m north.
        db.execSQL(
            """INSERT INTO place VALUES
               (1,'$CTB','Kerb','路','路',22.3,114.1,90.0,6),
               (2,'KMB:FAR','Far','遠','远',22.3018,114.1,NULL,1)""",
        )
        fun pole(pk: Int, id: String, place: Int, member: Int, lat: Double) = db.execSQL(
            """INSERT INTO pole VALUES ($pk,'$id','${id.substringBefore(':')}','${id.substringAfter(':')}',
               '$id','$id','$id',$lat,114.1,$place,$member)""",
        )
        pole(1, CTB, 1, 1, 22.3)
        pole(2, GMB, 1, 2, 22.30005)
        pole(3, KMB, 1, 3, 22.3001)
        pole(4, KMB_ALIAS, 1, 3, 22.3001)
        pole(5, "KMB:FAR", 2, 5, 22.3018)

        fun route(pk: Int, op: String, no: String, bound: String, type: String, opId: String?, rev: Int?) =
            db.execSQL(
                """INSERT INTO route VALUES ($pk,'r$pk','$op','$no','$bound','$type',
                   ${opId?.let { "'$it'" }},${if (op == "GMB") "'NT'" else "NULL"},'$no',
                   'A','甲','甲','to $pk','乙','乙','{"fareFull":"6.7","patterns":[]}',$rev,1,NULL)""",
            )
        route(1, "KMB", "265B", "outbound", "1", null, null)
        route(2, "KMB", "265M", "outbound", "2", null, null)
        route(3, "CTB", "107", "inbound", "1", null, null)
        route(4, "GMB", "21K", "outbound", "1", "2001276", null)
        route(5, "KMB", "6", "outbound", "1", null, 6)
        route(6, "KMB", "6", "inbound", "1", null, 5)
        // The variant the dataset lists only at the pole next door.
        route(7, "GMB", "9", "outbound", "1", "2004078", null)
        // Joins that must not cross: the same minibus number, another region's route_id.
        route(8, "GMB", "21K", "outbound", "1", "9999999", null)

        route(9, "CTB", "85", "outbound", "1", null, null)

        db.execSQL(
            """INSERT INTO route_stop VALUES (1,10,3,'8.1'),(2,7,4,'5.0'),(3,30,1,'11.0'),
               (4,1,2,NULL),(4,17,2,NULL),(4,9,5,NULL),(7,5,1,NULL),(8,1,5,NULL),
               (5,1,3,'6.7'),(5,2,5,'6.7'),(5,3,4,'5.8'),(6,1,4,NULL),(6,2,5,NULL),(9,1,1,NULL),(9,2,5,NULL),(9,3,1,NULL)""",
        )
        db.close()
        return file
    }

    /** The dataset the app ships, when it has been emitted. */
    fun shipped(): StaticStore {
        val file = File(System.getProperty("nextbus.dataset"))
        assumeTrue(file.isFile, "no $file: run `pnpm dataset:sqlite`")
        return StaticStore(BundledSQLiteDriver(), file.path)
    }
}

internal fun recorded(name: String): String =
    TestDataset::class.java.getResource("/$name.json")!!.readText()
