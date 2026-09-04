package dev.filecheck.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import dev.filecheck.core.*
import dev.filecheck.provider.DirectoryCollection
import kotlinx.coroutines.launch
import java.awt.FileDialog
import java.awt.Frame
import java.nio.file.Path
import java.util.UUID

fun main() = application { Window(onCloseRequest=::exitApplication,title="File Integrity Checker") { MaterialTheme { VerificationApp() } } }
@Composable fun VerificationApp() { var reference by remember { mutableStateOf<Path?>(null) };var candidate by remember { mutableStateOf<Path?>(null) };var progress by remember { mutableStateOf<ScanProgress?>(null) };var result by remember { mutableStateOf<ComparisonResult?>(null) };var policy by remember { mutableStateOf(IdentityPolicy.CONTENT) };val scope=rememberCoroutineScope()
    Column(Modifier.padding(24.dp).fillMaxSize(),verticalArrangement=Arrangement.spacedBy(12.dp)) { Text("File collection verification",style=MaterialTheme.typography.h4);Text("Home · create a task, scan collections, and inspect the result")
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) { Button({ reference=chooseDirectory() }) { Text("Reference directory") };Text(reference?.toString()?:"Not selected") };Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) { Button({candidate=chooseDirectory()}){Text("Candidate directory")};Text(candidate?.toString()?:"Not selected") }
        Row { IdentityPolicy.entries.forEach { Row { RadioButton(policy==it,{policy=it});Text(it.name,Modifier.padding(top=12.dp,end=8.dp)) } } }
        Button(enabled=reference!=null&&candidate!=null,onClick={scope.launch { result=null;val ref=DirectoryCollection(UUID.randomUUID().toString(),"Reference",reference!!).scan(onProgress={progress=it});val cand=DirectoryCollection(UUID.randomUUID().toString(),"Candidate",candidate!!).scan(onProgress={progress=it});result=MultisetComparator().compare(ref,cand,ComparisonPolicy(policy)) }}){Text("Scan and compare")}
        progress?.let { LinearProgressIndicator(if(it.discoveredFiles==0L) 0f else it.completedFiles.toFloat()/it.discoveredFiles,Modifier.fillMaxWidth());Text("Scan: ${it.completedFiles}/${it.discoveredFiles} · ${it.readBytes}/${it.totalBytes} bytes · errors ${it.errors}") }
        result?.let { r->Text("Result: ${r.status}",style=MaterialTheme.typography.h5);Text("Matched ${r.summary.matchedCount} · Missing ${r.summary.missingCount} · Extra ${r.summary.extraCount} · Count mismatch ${r.summary.countMismatchCount} · Read errors ${r.summary.unreadableCount} · Hash errors ${r.summary.hashErrorCount}");LazyColumn { items(r.details.size){i->val d=r.details[i];Text("${d.status}: ${d.referenceCount} vs ${d.candidateCount} ${d.referencePaths.firstOrNull().orEmpty()}",Modifier.padding(4.dp))} } }
    }
}
private fun chooseDirectory():Path? { val dialog=FileDialog(null as Frame?,"Choose directory",FileDialog.LOAD);dialog.isVisible=true;return dialog.directory?.let { Path.of(it) } }
