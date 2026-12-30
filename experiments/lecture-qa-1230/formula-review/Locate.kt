import com.justcolaboy.boardnote.data.*
import java.util.Base64
fun main(){
 System.`in`.bufferedReader().forEachLine { line ->
 val z=line.split('\t')
 val rect=FormulaRegion(z[2].toDouble(),z[3].toDouble(),z[4].toDouble(),z[5].toDouble())
 val t=String(Base64.getDecoder().decode(z[6]),Charsets.UTF_8)
 val quad=(0..3).map{ FormulaPoint(z[7+2*it].toDouble(),z[8+2*it].toDouble()) };val result=FormulaRegions.locate(t,rect)
 println(z[0]+"\t"+z[1]+"\t"+result.joinToString(";"){(listOf(it.left,it.top,it.right,it.bottom)+FormulaRegions.project(it,quad).flatMap{p->listOf(p.x,p.y)}).joinToString(",")})
 }
}
