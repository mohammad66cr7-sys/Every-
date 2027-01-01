package ir.hamkharj.app

import android.os.Bundle
import android.app.DatePickerDialog
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.hamkharj.app.domain.*
import ir.hamkharj.app.data.HamKharjDatabase
import ir.hamkharj.app.data.HamKharjRepository
import ir.hamkharj.app.data.PersonalDebtEntity
import ir.hamkharj.app.data.GroupSummary
import ir.hamkharj.app.data.GroupExpenseEntity
import ir.hamkharj.app.data.SupabaseRestClient
import ir.hamkharj.app.data.SupabaseConfigStore
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.Date
import java.util.Calendar
import java.time.LocalDate
import java.time.ZoneId

private val Ink = Color(0xFF090909)
private val Panel = Color(0xFF171717)
private val Gold = Color(0xFFD6B15E)
private val Muted = Color(0xFFB5B0A4)

class MainActivity : ComponentActivity() {
 override fun onCreate(savedInstanceState: Bundle?) {
  super.onCreate(savedInstanceState)
  setContent { HamKharjApp() }
 }
}

@Composable
private fun HamKharjApp() {
 var tab by remember { mutableIntStateOf(0) }
 val context = androidx.compose.ui.platform.LocalContext.current
 val repository = remember(context) { HamKharjRepository(HamKharjDatabase.get(context).dao()) }
 val supabaseClient = remember(context) { SupabaseRestClient(context) }
 val ledger by repository.observePersonalLedger().collectAsState(initial = emptyList())
 val groups by repository.observeGroups().collectAsState(initial = emptyList())
 MaterialTheme(colorScheme = darkColorScheme(background=Ink, surface=Panel, primary=Gold, onPrimary=Ink, onBackground=Color.White, onSurface=Color.White)) {
  Scaffold(containerColor=Ink, bottomBar={
   NavigationBar(containerColor=Panel, contentColor=Gold) {
    NavigationBarItem(tab==0,{tab=0},icon={Icon(Icons.Default.AccountBalanceWallet,null)},label={Text("خانه")})
    NavigationBarItem(tab==1,{tab=1},icon={Icon(Icons.Default.Groups,null)},label={Text("گروه‌ها")})
    NavigationBarItem(tab==2,{tab=2},icon={Icon(Icons.Default.Person,null)},label={Text("بدهی‌ها")})
    NavigationBarItem(tab==3,{tab=3},icon={Icon(Icons.Default.Cloud,null)},label={Text("همگام‌سازی")})
   }
  }) { pad ->
   when(tab) {
    0 -> HomeScreen(ledger, groups, Modifier.padding(pad))
    1 -> GroupScreen(groups, onCreateGroup = { name, members -> repository.createGroup(name, members, System.currentTimeMillis()) }, onAddExpense = { groupId, title, payerId, amount, memberIds, shares, paymentType -> repository.addGroupExpense(groupId, title, payerId, amount, memberIds, shares, System.currentTimeMillis(), paymentType) }, onReviewExpense = { expenseId, approved -> repository.reviewGroupExpense(expenseId, approved) }, onDeleteExpense = { expenseId -> repository.deleteGroupExpense(expenseId) }, onUpdateExpense = { expenseId, groupId, title, payerId, amount, memberIds, shares, paymentType -> repository.updateGroupExpense(expenseId, groupId, title, payerId, amount, memberIds, shares, System.currentTimeMillis(), paymentType) }, onRenameGroup = { id, name -> repository.renameGroup(id, name) }, onAddMember = { id, name -> repository.addGroupMember(id, name) }, onRemoveMember = { id, personId -> repository.removeGroupMember(id, personId) }, onDeleteGroup = { id -> repository.deleteGroup(id) }, modifier=Modifier.padding(pad))
    2 -> DebtScreen(ledger, onAddDebt = { debtor, creditor, amount, note, dueDateEpochDay ->
     repository.addDebt(PersonalDebtEntity(UUID.randomUUID().toString(), debtor, creditor, amount, System.currentTimeMillis(), note, dueDateEpochDay))
    }, onRepay = { debtor, creditor, amount, note ->
     repository.repay(debtor, creditor, amount, note, System.currentTimeMillis(), UUID.randomUUID().toString())
    }, onUpdateEntry = { id, kind, amount, note, dueDateEpochDay -> repository.updatePersonalEntry(id, kind, amount, note, dueDateEpochDay) },
       onDeleteEntry = { id, kind -> repository.deletePersonalEntry(id, kind) }, modifier=Modifier.padding(pad))
    else -> SyncScreen(supabaseClient, HamKharjDatabase.get(context).dao(), Modifier.padding(pad))
   }
  }
 }
}

@Composable
private fun GroupScreen(
 groups: List<GroupSummary>,
 onCreateGroup: suspend (String, List<String>) -> Unit,
 onAddExpense: suspend (String, String, String, Long, List<String>, List<Long>, String) -> Unit,
 onReviewExpense: suspend (String, Boolean) -> Unit,
 onDeleteExpense: suspend (String) -> Unit,
 onUpdateExpense: suspend (String, String, String, String, Long, List<String>, List<Long>, String) -> Unit,
 onRenameGroup: suspend (String, String) -> Unit,
 onAddMember: suspend (String, String) -> Unit,
 onRemoveMember: suspend (String, String) -> Unit,
 onDeleteGroup: suspend (String) -> Unit,
 modifier: Modifier = Modifier
) {
 var showCreate by remember { mutableStateOf(false) }
 var expenseGroup by remember { mutableStateOf<GroupSummary?>(null) }
 var expenseToEdit by remember { mutableStateOf<Pair<GroupSummary, GroupExpenseEntity>?>(null) }
 var expenseToView by remember { mutableStateOf<Pair<GroupSummary, GroupExpenseEntity>?>(null) }
 var groupToManage by remember { mutableStateOf<GroupSummary?>(null) }
 var groupToDelete by remember { mutableStateOf<GroupSummary?>(null) }
 var error by remember { mutableStateOf("") }
 val scope = rememberCoroutineScope()
 LazyColumn(modifier.fillMaxSize().padding(18.dp), verticalArrangement=Arrangement.spacedBy(12.dp)) {
  item {
   Spacer(Modifier.height(16.dp))
   Text("گروه‌های من", color=Color.White, fontSize=27.sp, fontWeight=FontWeight.Bold)
   Text("هزینه‌های سفر، خانواده و دوستان را با هم ثبت و تقسیم کن.", color=Muted, fontSize=13.sp)
  }
  item {
   Button(onClick={showCreate=true}, modifier=Modifier.fillMaxWidth(), colors=ButtonDefaults.buttonColors(containerColor=Gold,contentColor=Ink)) {
    Text("＋ ساخت گروه جدید")
   }
  }
  if(groups.isEmpty()) item { InfoCard("هنوز گروهی نساخته‌ای. برای شروع یک گروه بساز و اعضا را اضافه کن.") }
  items(groups, key={it.group.id}) { summary ->
   Card(colors=CardDefaults.cardColors(containerColor=Panel), shape=RoundedCornerShape(18.dp), modifier=Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp), verticalArrangement=Arrangement.spacedBy(8.dp)) {
     Text(summary.group.name, color=Gold, fontSize=19.sp, fontWeight=FontWeight.Bold)
     Text("اعضا: "+summary.members.joinToString("، "){it.displayName}, color=Muted, fontSize=12.sp)
     Text("تعداد هزینه‌ها: "+summary.expenses.size, color=Color.White, fontSize=12.sp)
     Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
      OutlinedButton(onClick={groupToManage=summary},modifier=Modifier.weight(1f)) { Text("مدیریت گروه",color=Gold,fontSize=11.sp) }
      OutlinedButton(onClick={groupToDelete=summary},modifier=Modifier.weight(1f),colors=ButtonDefaults.outlinedButtonColors(contentColor=Color(0xFFFF7777))) { Text("حذف گروه",fontSize=11.sp) }
     }
     if (summary.expenses.isNotEmpty()) {
      Text("وضعیت حساب اعضا", color=Gold, fontWeight=FontWeight.SemiBold, fontSize=14.sp)
      summary.members.forEach { member ->
       val balance = summary.netBalances[member.id] ?: 0L
       val status = when {
        balance > 0L -> "طلبکار"
        balance < 0L -> "بدهکار"
        else -> "تسویه"
       }
       Text(member.displayName + ": " + status + " — " + money(kotlin.math.abs(balance)) + " تومان", color=Color.White, fontSize=12.sp)
      }
      if (summary.suggestedSettlements.isNotEmpty()) {
       Text("تسویه‌های پیشنهادی", color=Gold, fontWeight=FontWeight.SemiBold, fontSize=14.sp)
       summary.suggestedSettlements.forEach { settlement ->
        val debtor = summary.members.firstOrNull { it.id == settlement.fromPersonId }?.displayName ?: "عضو"
        val creditor = summary.members.firstOrNull { it.id == settlement.toPersonId }?.displayName ?: "عضو"
        Text(debtor + " ← " + creditor + " : " + money(settlement.amount.value) + " تومان", color=Muted, fontSize=12.sp)
       }
      }
     }
     Button(onClick={expenseGroup=summary}, colors=ButtonDefaults.buttonColors(containerColor=Gold,contentColor=Ink), modifier=Modifier.fillMaxWidth()) { Text("ثبت هزینه مشترک") }
     summary.expenses.forEach { expense ->
      Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.SpaceBetween) {
       Column(Modifier.weight(1f)) {
        Text(expense.title, color=Color.White, fontSize=13.sp, fontWeight=FontWeight.SemiBold)
        Text(money(expense.totalAmount)+" تومان", color=Muted, fontSize=12.sp)
        Text(if(expense.paymentType=="CASH") "پرداخت نقدی" else "پرداخت غیرنقدی", color=Muted, fontSize=10.sp)
        Text(when(expense.status) { "PENDING" -> "در انتظار تأیید"; "APPROVED" -> "تأیید شده"; else -> "رد شده" }, color=if(expense.status=="REJECTED") Color(0xFFFF7777) else Gold, fontSize=10.sp)
        Text(persianDateTime(expense.createdAt), color=Muted, fontSize=10.sp)
        TextButton(onClick={ expenseToView = summary to expense }, contentPadding=PaddingValues(0.dp)) { Text("جزئیات هزینه", color=Gold, fontSize=11.sp) }
       }
       Row(verticalAlignment=Alignment.CenterVertically) {
        if(expense.status=="PENDING") {
         TextButton(onClick={
          scope.launch { try { onReviewExpense(expense.id,true); error="" } catch(e:Exception) { error="تأیید هزینه انجام نشد." } }
         }) { Text("تأیید",color=Gold) }
         TextButton(onClick={
          scope.launch { try { onReviewExpense(expense.id,false); error="" } catch(e:Exception) { error="رد هزینه انجام نشد." } }
         }) { Text("رد",color=Color(0xFFFF7777)) }
         TextButton(onClick={ expenseToEdit = summary to expense }) {
          Text("ویرایش", color=Gold)
         }
        }
        TextButton(onClick={
         scope.launch {
          try { onDeleteExpense(expense.id); error="" }
          catch(e:Exception) { error="حذف هزینه انجام نشد." }
         }
        }) { Text("حذف", color=Color(0xFFFF7777)) }
       }
      }
     }
    }
   }
  }
 }
 if(showCreate) GroupCreateDialog(onDismiss={showCreate=false}) { name, members ->
  scope.launch {
   try { onCreateGroup(name,members); showCreate=false; error="" }
   catch(e:Exception) { error="ساخت گروه انجام نشد؛ نام گروه و حداقل دو عضو را بررسی کن." }
  }
 }
 groupToManage?.let { selected ->
  GroupManageDialog(
   group=selected,
   onDismiss={groupToManage=null},
   onRename=onRenameGroup,
   onAddMember=onAddMember,
   onRemoveMember=onRemoveMember
  )
 }
 groupToDelete?.let { selected ->
  AlertDialog(onDismissRequest={groupToDelete=null},containerColor=Panel,
   title={Text("حذف گروه",color=Gold,fontWeight=FontWeight.Bold)},
   text={Text("گروه «"+selected.group.name+"» و تمام هزینه‌ها و سهم‌های ثبت‌شده آن حذف می‌شوند. این کار قابل بازگشت نیست. ادامه می‌دهی؟",color=Color.White)},
   confirmButton={TextButton(onClick={
    scope.launch { try { onDeleteGroup(selected.group.id);groupToDelete=null;error="" } catch(e:Exception) { error="حذف گروه انجام نشد.";groupToDelete=null } }
   }){Text("حذف کامل",color=Color(0xFFFF7777))}},
   dismissButton={TextButton(onClick={groupToDelete=null}){Text("انصراف",color=Muted)}}
  )
 }
 expenseGroup?.let { selected ->
  GroupExpenseDialog(selected, onDismiss={expenseGroup=null}) { title,payer,amount,shares,paymentType ->
   scope.launch {
    try {
     onAddExpense(selected.group.id,title,payer,amount,selected.members.map { it.id },shares,paymentType)
     expenseGroup=null; error=""
    } catch(e:Exception) {
     error=if(e.message?.contains("Possible duplicate",true)==true) "هزینه‌ای با همین عنوان، مبلغ و پرداخت‌کننده به‌تازگی ثبت شده است." else "ثبت هزینه انجام نشد؛ پرداخت‌کننده و مبلغ را بررسی کن."
    }
   }
  }
 }
 expenseToEdit?.let { (selected, expense) ->
  GroupExpenseDialog(
   selected,
   onDismiss={expenseToEdit=null},
   initialExpense=expense,
   initialShares=selected.sharesByExpense[expense.id].orEmpty()
  ) { title,payer,amount,shares,paymentType ->
   scope.launch {
    try {
     onUpdateExpense(expense.id, selected.group.id, title, payer, amount, selected.members.map { it.id }, shares, paymentType)
     expenseToEdit=null; error=""
    } catch(e:Exception) { error="ویرایش هزینه انجام نشد؛ مبلغ و سهم اعضا را بررسی کن." }
   }
  }
 }
 expenseToView?.let { (selected, expense) ->
  val payer = selected.members.firstOrNull { it.id == expense.paidByPersonId }?.displayName ?: "نامشخص"
  val shares = selected.sharesByExpense[expense.id].orEmpty()
  AlertDialog(onDismissRequest={expenseToView=null}, containerColor=Panel,
   title={Text("جزئیات هزینه",color=Gold,fontWeight=FontWeight.Bold)},
   text={Column(verticalArrangement=Arrangement.spacedBy(7.dp)) {
    Text("گروه: "+selected.group.name,color=Color.White)
    Text("عنوان: "+expense.title,color=Color.White)
    Text("پرداخت‌کننده: "+payer,color=Muted)
    Text("مبلغ کل: "+money(expense.totalAmount)+" تومان",color=Gold,fontWeight=FontWeight.Bold)
    Text("روش پرداخت: "+if(expense.paymentType=="CASH") "نقدی" else "غیرنقدی",color=Muted)
    Text("وضعیت: "+when(expense.status) { "PENDING" -> "در انتظار تأیید"; "APPROVED" -> "تأیید شده"; else -> "رد شده" },color=if(expense.status=="REJECTED") Color(0xFFFF7777) else Gold)
    Text("تاریخ: "+persianDateTime(expense.createdAt),color=Muted)
    Divider(color=Gold.copy(alpha=0.35f))
    Text("سهم اعضا",color=Gold,fontWeight=FontWeight.SemiBold)
    selected.members.forEach { member -> Text(member.displayName+" : "+money(shares[member.id] ?: 0L)+" تومان",color=Color.White,fontSize=12.sp) }
   }},
   confirmButton={TextButton(onClick={expenseToView=null}){Text("بستن",color=Gold)}}
  )
 }
 if(error.isNotBlank()) AlertDialog(onDismissRequest={error=""}, title={Text("خطا",color=Gold)}, text={Text(error,color=Color.White)}, confirmButton={TextButton(onClick={error=""}){Text("باشه",color=Gold)}}, containerColor=Panel)
}

@Composable
private fun GroupManageDialog(
 group:GroupSummary,
 onDismiss:()->Unit,
 onRename:suspend (String,String)->Unit,
 onAddMember:suspend (String,String)->Unit,
 onRemoveMember:suspend (String,String)->Unit
) {
 var name by remember(group.group.id,group.group.name) { mutableStateOf(group.group.name) }
 var newMember by remember { mutableStateOf("") }
 var error by remember { mutableStateOf("") }
 var busy by remember { mutableStateOf(false) }
 val scope=rememberCoroutineScope()
 AlertDialog(onDismissRequest=onDismiss,containerColor=Panel,
  title={Text("مدیریت گروه",color=Gold,fontWeight=FontWeight.Bold)},
  text={Column(verticalArrangement=Arrangement.spacedBy(9.dp)) {
   OutlinedTextField(name,{name=it;error=""},label={Text("نام گروه")},singleLine=true)
   OutlinedButton(enabled=!busy && name.isNotBlank() && name.trim()!=group.group.name,onClick={
    busy=true
    scope.launch { try { onRename(group.group.id,name.trim());error="" } catch(e:Exception) { error="تغییر نام گروه انجام نشد." } finally { busy=false } }
   },modifier=Modifier.fillMaxWidth()) { Text("ذخیره نام گروه",color=Gold) }
   Divider(color=Gold.copy(alpha=0.3f))
   Text("اعضای گروه",color=Gold,fontWeight=FontWeight.SemiBold)
   group.members.forEach { member ->
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
     Text(member.displayName,color=Color.White,fontSize=13.sp)
     TextButton(enabled=!busy && group.members.size>2,onClick={
      busy=true
      scope.launch { try { onRemoveMember(group.group.id,member.id);error="" } catch(e:Exception) { error="این عضو قابل حذف نیست؛ ممکن است در هزینه‌های قبلی ثبت شده باشد یا گروه به حداقل دو عضو برسد." } finally { busy=false } }
     }) { Text("حذف عضو",color=Color(0xFFFF7777),fontSize=11.sp) }
    }
   }
   Divider(color=Gold.copy(alpha=0.3f))
   OutlinedTextField(newMember,{newMember=it;error=""},label={Text("نام عضو جدید")},singleLine=true)
   OutlinedButton(enabled=!busy && newMember.isNotBlank(),onClick={
    busy=true
    scope.launch { try { onAddMember(group.group.id,newMember.trim());newMember="";error="" } catch(e:Exception) { error="افزودن عضو انجام نشد؛ نام تکراری نباشد." } finally { busy=false } }
   },modifier=Modifier.fillMaxWidth()) { Text("افزودن عضو",color=Gold) }
   Text("عضوی که در هزینه‌های قبلی سهم یا پرداخت دارد حذف نمی‌شود تا سوابق مالی خراب نشود.",color=Muted,fontSize=10.sp)
   if(error.isNotBlank()) Text(error,color=Color(0xFFFF7777),fontSize=11.sp)
  }},
  confirmButton={TextButton(onClick=onDismiss){Text("بستن",color=Gold)}}
 )
}

@Composable
private fun GroupCreateDialog(onDismiss:()->Unit, onSave:suspend (String,List<String>)->Unit) {
 var name by remember { mutableStateOf("") }
 var members by remember { mutableStateOf("") }
 var error by remember { mutableStateOf("") }
 var saving by remember { mutableStateOf(false) }
 val scope=rememberCoroutineScope()
 AlertDialog(onDismissRequest=onDismiss, containerColor=Panel,
  title={Text("ساخت گروه",color=Gold,fontWeight=FontWeight.Bold)},
  text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
   OutlinedTextField(name,{name=it;error=""},label={Text("نام گروه")},singleLine=true)
   OutlinedTextField(members,{members=it;error=""},label={Text("نام اعضا با ویرگول جدا شود")},placeholder={Text("مثلاً علی، رضا، محمد")})
   Text("حداقل دو عضو وارد کن. فعلاً اعضا روی همین دستگاه ذخیره می‌شوند.",color=Muted,fontSize=11.sp)
   if(error.isNotBlank()) Text(error,color=Color(0xFFFF7777),fontSize=12.sp)
  }},
  confirmButton={TextButton(enabled=!saving,onClick={
   val list=members.split(',', '،').map{it.trim()}.filter{it.isNotEmpty()}.distinctBy{it.lowercase()}
   if(name.isBlank()||list.size<2) error="نام گروه و حداقل دو عضو لازم است."
   else { saving=true; scope.launch { try { onSave(name.trim(),list) } catch(e:Exception) { error="ساخت گروه ناموفق بود."; saving=false } } }
  }){Text(if(saving)"در حال ذخیره..." else "ساخت گروه",color=Gold)}},
  dismissButton={TextButton(onClick=onDismiss){Text("انصراف",color=Muted)}}
 )
}

@Composable
private fun GroupExpenseDialog(
 group:GroupSummary,
 onDismiss:()->Unit,
 initialExpense:GroupExpenseEntity?=null,
 initialShares:Map<String,Long> = emptyMap(),
 onSave:suspend (String,String,Long,List<Long>,String)->Unit
) {
 var title by remember(initialExpense?.id) { mutableStateOf(initialExpense?.title.orEmpty()) }
 var payerName by remember(initialExpense?.id) { mutableStateOf(group.members.firstOrNull { it.id == initialExpense?.paidByPersonId }?.displayName ?: group.members.firstOrNull()?.displayName.orEmpty()) }
 var amount by remember(initialExpense?.id) { mutableStateOf(initialExpense?.totalAmount?.toString().orEmpty()) }
 var shareText by remember(initialExpense?.id) { mutableStateOf(if (initialExpense == null) "" else group.members.joinToString("،") { (initialShares[it.id] ?: 0L).toString() }) }
 var paymentType by remember(initialExpense?.id) { mutableStateOf(initialExpense?.paymentType ?: "CASH") }
 var error by remember { mutableStateOf("") }
 var saving by remember { mutableStateOf(false) }
 val scope=rememberCoroutineScope()
 AlertDialog(onDismissRequest=onDismiss,containerColor=Panel,
  title={Text((if(initialExpense==null) "ثبت هزینه در " else "ویرایش هزینه در ")+group.group.name,color=Gold,fontWeight=FontWeight.Bold)},
  text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
   OutlinedTextField(title,{title=it;error=""},label={Text("عنوان هزینه")},singleLine=true)
   Text("روش پرداخت",color=Gold,fontSize=12.sp,fontWeight=FontWeight.SemiBold)
   Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
    FilterChip(selected=paymentType=="CASH",onClick={paymentType="CASH"},label={Text("نقدی")})
    FilterChip(selected=paymentType=="NON_CASH",onClick={paymentType="NON_CASH"},label={Text("غیرنقدی")})
   }
   OutlinedTextField(payerName,{payerName=it;error=""},label={Text("چه کسی پرداخت کرد؟")},singleLine=true)
   OutlinedTextField(amount,{amount=it.filter(Char::isDigit);error=""},label={Text("مبلغ کل به تومان")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),singleLine=true)
   OutlinedTextField(
    value = shareText,
    onValueChange = { newText ->
     shareText = newText.filter { character ->
      character.isDigit() || character == ',' || character == '،' || character.isWhitespace()
     }
     error = ""
    },
    label = { Text("سهم هر عضو به ترتیب اعضای گروه") },
    placeholder = { Text("مثلاً ۱۰۰۰۰، ۲۰۰۰۰، ۳۰۰۰۰") }
   )
   Text("نام اعضا به ترتیب: " + group.members.joinToString(separator = "، ", transform = { member -> member.displayName }) + " — مجموع سهم‌ها باید دقیقاً برابر مبلغ کل باشد.", color=Muted, fontSize=11.sp)
   if(error.isNotBlank()) Text(error,color=Color(0xFFFF7777),fontSize=12.sp)
  }},
  confirmButton={TextButton(enabled=!saving,onClick={
   val value=amount.toLongOrNull()
   val payer=group.members.firstOrNull{it.displayName.equals(payerName.trim(),true)}
   val shares=shareText.split(',', '،').map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { it.toLongOrNull() }
   when {
    title.isBlank()->error="عنوان هزینه را وارد کن."
    payer==null->error="نام پرداخت‌کننده باید یکی از اعضای گروه باشد."
    value==null||value<=0L->error="مبلغ معتبر وارد کن."
    shareText.isBlank()->error="سهم اعضا را به ترتیب نمایش‌داده‌شده وارد کن."
    shares.size!=group.members.size->error="برای هر عضو دقیقاً یک سهم وارد کن."
    shares.any { it < 0L }->error="سهم منفی مجاز نیست."
    shares.sum()!=value->error="مجموع سهم اعضا باید دقیقاً برابر مبلغ کل باشد."
    else->{saving=true;scope.launch{try{onSave(title.trim(),payer.id,value,shares,paymentType)}catch(e:Exception){error="ذخیره هزینه ناموفق بود؛ مجموع سهم‌ها را بررسی کن."}finally{saving=false}}}
   }
  }){Text(if(saving)"در حال ذخیره..." else if(initialExpense==null) "ثبت هزینه" else "ذخیره تغییرات",color=Gold)}},
  dismissButton={TextButton(onClick=onDismiss){Text("انصراف",color=Muted)}}
 )
}

@Composable
private fun HomeScreen(ledger:List<PersonalDebtEntry>, groups:List<GroupSummary>, modifier:Modifier=Modifier) {
 val context = androidx.compose.ui.platform.LocalContext.current
 val reminderPrefs = remember(context) { context.getSharedPreferences("hamkharj_reminders", android.content.Context.MODE_PRIVATE) }
 var remindersEnabled by remember { mutableStateOf(reminderPrefs.getBoolean("daily_enabled", false)) }
 val notificationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
  if (granted) {
   DebtReminderWorker.enable(context)
   reminderPrefs.edit().putBoolean("daily_enabled", true).apply()
   remindersEnabled = true
   Toast.makeText(context, "یادآوری روزانه فعال شد.", Toast.LENGTH_SHORT).show()
  } else {
   Toast.makeText(context, "برای یادآوری، اجازه اعلان لازم است.", Toast.LENGTH_LONG).show()
  }
 }
 val pdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
  if (uri != null) {
   val balancesForPdf = FinanceEngine.personalBalances(ledger)
   val lines = buildList {
    add("گزارش مالی هم‌خرج")
    add("تاریخ تهیه: " + persianDateTime(System.currentTimeMillis()))
    add("")
    add("خلاصه بدهی و طلب شخصی")
    add("کل بدهی‌های ثبت‌شده: " + money(ledger.filter { it.kind == PersonalEntryKind.DEBT }.sumOf { it.amount.value }) + " تومان")
    add("کل بازپرداخت‌ها: " + money(ledger.filter { it.kind == PersonalEntryKind.REPAYMENT }.sumOf { it.amount.value }) + " تومان")
    add("مانده‌های باز پس از خالص‌سازی: " + balancesForPdf.size + " حساب")
    balancesForPdf.forEach { (pair, amount) -> add(pair.first + " به " + pair.second + ": " + money(amount) + " تومان") }
    add("")
    add("هزینه‌های گروهی")
    add("تعداد گروه‌ها: " + groups.size)
    add("مجموع هزینه‌ها: " + money(groups.sumOf { group -> group.expenses.filter { it.status=="APPROVED" }.sumOf { it.totalAmount } }) + " تومان")
    groups.forEach { group ->
     add("")
     add("گروه: " + group.group.name)
     add("جمع هزینه‌های تأییدشده: " + money(group.expenses.filter { it.status=="APPROVED" }.sumOf { it.totalAmount }) + " تومان")
     group.expenses.forEach { expense -> add(expense.title + " | " + money(expense.totalAmount) + " تومان | " + (when(expense.status) { "PENDING" -> "در انتظار تأیید"; "APPROVED" -> "تأیید شده"; else -> "رد شده" }) + " | " + (if(expense.paymentType=="CASH") "نقدی" else "غیرنقدی") + " | " + persianDateTime(expense.createdAt)) }
    }
    add("")
    add("تاریخچه بدهی‌ها و بازپرداخت‌ها")
    ledger.sortedBy { it.createdAtEpochMillis }.forEach { entry ->
     add((if (entry.kind == PersonalEntryKind.DEBT) "بدهی" else "بازپرداخت") + ": " + entry.fromPersonId + " ← " + entry.toPersonId + " | " + money(entry.amount.value) + " تومان | " + persianDateTime(entry.createdAtEpochMillis))
     if (entry.note.isNotBlank()) add("توضیحات: " + entry.note)
    }
    add("")
    add("این گزارش بر اساس اطلاعات ذخیره‌شده روی همین دستگاه تهیه شده است.")
   }
   try {
    PdfReportWriter.write(context, uri, lines)
    Toast.makeText(context, "گزارش PDF ذخیره شد.", Toast.LENGTH_LONG).show()
   } catch (e: Exception) {
    Toast.makeText(context, "ساخت PDF ناموفق بود.", Toast.LENGTH_LONG).show()
   }
  }
 }
 val personalBalances = FinanceEngine.personalBalances(ledger)
 val outstanding = personalBalances.values.sum()
 val debtCreated = ledger.filter { it.kind == PersonalEntryKind.DEBT }.sumOf { it.amount.value }
 val repayments = ledger.filter { it.kind == PersonalEntryKind.REPAYMENT }.sumOf { it.amount.value }
 val groupExpenses = groups.sumOf { group -> group.expenses.filter { it.status=="APPROVED" }.sumOf { it.totalAmount } }
 val groupCount = groups.size
 val expenseCount = groups.sumOf { group -> group.expenses.count { it.status=="APPROVED" } }
 LazyColumn(modifier.fillMaxSize().padding(20.dp),verticalArrangement=Arrangement.spacedBy(15.dp)) {
  item {
   Spacer(Modifier.height(18.dp))
   Text("HAMKHARJ",color=Gold,fontSize=13.sp,letterSpacing=3.sp,fontWeight=FontWeight.Bold)
   Text("هم‌خرج",color=Color.White,fontSize=32.sp,fontWeight=FontWeight.Bold)
   Text("گزارش خلاصه حساب‌وکتاب",color=Muted)
  }
  item {
   Button(onClick={ pdfLauncher.launch("HamKharj-Report.pdf") }, modifier=Modifier.fillMaxWidth(), colors=ButtonDefaults.buttonColors(containerColor=Gold,contentColor=Ink)) { Text("دریافت گزارش PDF") }
  }
  item {
   Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(16.dp),modifier=Modifier.fillMaxWidth()) {
    Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
     Column(Modifier.weight(1f)) {
      Text("یادآوری سررسید بدهی",color=Color.White,fontWeight=FontWeight.SemiBold)
      Text("بررسی روزانه بدهی‌های سررسیدشده و عقب‌افتاده",color=Muted,fontSize=11.sp)
     }
     Switch(checked=remindersEnabled,onCheckedChange={ enabled ->
      if (!enabled) {
       DebtReminderWorker.disable(context)
       reminderPrefs.edit().putBoolean("daily_enabled", false).apply()
       remindersEnabled = false
      } else if (android.os.Build.VERSION.SDK_INT >= 33 &&
       androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
       notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
      } else {
       DebtReminderWorker.enable(context)
       reminderPrefs.edit().putBoolean("daily_enabled", true).apply()
       remindersEnabled = true
      }
     })
    }
   }
  }
  item {
   Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(22.dp),modifier=Modifier.fillMaxWidth()) {
    Column(Modifier.padding(20.dp), verticalArrangement=Arrangement.spacedBy(7.dp)) {
     Text("مانده خالص بدهی‌های شخصی",color=Muted)
     Text(money(outstanding)+" تومان",color=Gold,fontSize=25.sp,fontWeight=FontWeight.Bold)
     Text("این عدد پس از خالص‌سازی بدهی‌های متقابل محاسبه شده است.",color=Muted,fontSize=11.sp)
    }
   }
  }
  item {
   Text("گزارش بدهی و طلب شخصی",color=Gold,fontWeight=FontWeight.Bold,fontSize=17.sp)
   Row(horizontalArrangement=Arrangement.spacedBy(9.dp),modifier=Modifier.fillMaxWidth()) {
    Card(modifier=Modifier.weight(1f),colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(16.dp)) {
     Column(Modifier.padding(13.dp)) {
      Text("کل بدهی ثبت‌شده",color=Muted,fontSize=11.sp)
      Text(money(debtCreated),color=Color.White,fontSize=16.sp,fontWeight=FontWeight.Bold)
      Text("تومان",color=Muted,fontSize=10.sp)
     }
    }
    Card(modifier=Modifier.weight(1f),colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(16.dp)) {
     Column(Modifier.padding(13.dp)) {
      Text("کل بازپرداخت",color=Muted,fontSize=11.sp)
      Text(money(repayments),color=Color.White,fontSize=16.sp,fontWeight=FontWeight.Bold)
      Text("تومان",color=Muted,fontSize=10.sp)
     }
    }
   }
   Spacer(Modifier.height(7.dp))
   Text("مانده‌های باز: "+personalBalances.size+" حساب",color=Muted,fontSize=12.sp)
  }
  item {
   Text("گزارش هزینه‌های گروهی",color=Gold,fontWeight=FontWeight.Bold,fontSize=17.sp)
   Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(16.dp),modifier=Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
     Text("مجموع هزینه‌های ثبت‌شده",color=Muted,fontSize=12.sp)
     Text(money(groupExpenses)+" تومان",color=Gold,fontSize=21.sp,fontWeight=FontWeight.Bold)
     Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
      Text("تعداد گروه‌ها: "+groupCount,color=Color.White,fontSize=12.sp)
      Text("تعداد هزینه‌ها: "+expenseCount,color=Color.White,fontSize=12.sp)
     }
    }
   }
  }
  if(groups.isNotEmpty()) {
   item { Text("تفکیک گروه‌ها",color=Gold,fontWeight=FontWeight.Bold,fontSize=17.sp) }
   items(groups,key={it.group.id}) { group ->
    val total = group.expenses.sumOf { it.totalAmount }
    Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth()) {
     Column(Modifier.padding(14.dp)) {
      Text(group.group.name,color=Color.White,fontWeight=FontWeight.SemiBold)
      Text(money(total)+" تومان · "+group.expenses.size+" هزینه",color=Muted,fontSize=12.sp)
     }
    }
   }
  }
  item { Text("گزارش‌ها با اطلاعات ذخیره‌شده روی همین دستگاه محاسبه می‌شوند.",color=Muted,fontSize=11.sp) }
 }
}

@Composable
private fun DebtScreen(
 ledger:List<PersonalDebtEntry>,
 onAddDebt:suspend (String,String,Long,String,Long?)->Unit,
 onRepay:suspend (String,String,Long,String)->Unit,
 onUpdateEntry:suspend (String,PersonalEntryKind,Long,String,Long?)->Unit,
 onDeleteEntry:suspend (String,PersonalEntryKind)->Unit,
 modifier:Modifier=Modifier
) {
 var debtDialog by remember { mutableStateOf(false) }
 var payDialog by remember { mutableStateOf(false) }
 var editing by remember { mutableStateOf<PersonalDebtEntry?>(null) }
 var deleting by remember { mutableStateOf<PersonalDebtEntry?>(null) }
 var viewing by remember { mutableStateOf<PersonalDebtEntry?>(null) }
 var error by remember { mutableStateOf("") }
 val scope=rememberCoroutineScope()
 val balances=FinanceEngine.personalBalances(ledger)
 LazyColumn(modifier.fillMaxSize().padding(horizontal=18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
  item {
   Spacer(Modifier.height(18.dp))
   Text("حساب بدهی و طلب",color=Color.White,fontSize=27.sp,fontWeight=FontWeight.Bold)
   Text("هر تراکنش مشخص می‌کند چه کسی به چه کسی بدهکار است.",color=Muted,fontSize=13.sp)
  }
  item {
   Row(horizontalArrangement=Arrangement.spacedBy(9.dp),modifier=Modifier.fillMaxWidth()) {
    Button(onClick={debtDialog=true},modifier=Modifier.weight(1f),colors=ButtonDefaults.buttonColors(containerColor=Gold,contentColor=Ink)){Text("ثبت بدهی")}
    OutlinedButton(onClick={payDialog=true},modifier=Modifier.weight(1f)){Text("ثبت بازپرداخت",color=Gold)}
   }
  }
  item { Text("مانده‌های باز",color=Gold,fontWeight=FontWeight.Bold,fontSize=17.sp) }
  if(balances.isEmpty()) item { InfoCard("هنوز بدهی یا طلبی ثبت نشده است.") }
  else items(balances.entries.toList()) { (pair,amount) -> LedgerCard(pair.first+" به "+pair.second,amount,"مانده بدهی") }
  item { Text("تاریخچه تراکنش‌ها",color=Gold,fontWeight=FontWeight.Bold,fontSize=17.sp) }
  if(ledger.isEmpty()) item { InfoCard("تراکنش‌های ثبت‌شده اینجا نمایش داده می‌شوند.") }
  items(ledger.reversed(), key={it.id}) { entry ->
   Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(16.dp),modifier=Modifier.fillMaxWidth()) {
    Column(Modifier.padding(14.dp)) {
     Text(entry.fromPersonId+" ← "+entry.toPersonId,color=Color.White,fontWeight=FontWeight.SemiBold)
     Text((if(entry.kind==PersonalEntryKind.DEBT) "بدهی جدید: " else "بازپرداخت: ")+money(entry.amount.value)+" تومان",color=Gold,fontWeight=FontWeight.Bold)
     Text(persianDateTime(entry.createdAtEpochMillis),color=Muted,fontSize=10.sp)
     if(entry.kind==PersonalEntryKind.DEBT && entry.dueDateEpochDay!=null) Text("سررسید: "+persianDateOnly(entry.dueDateEpochDay),color=Gold,fontSize=11.sp)
     if(entry.note.isNotBlank()) Text(entry.note,color=Muted,fontSize=12.sp)
     TextButton(onClick={viewing=entry}, contentPadding=PaddingValues(0.dp)) { Text("مشاهده جزئیات",color=Gold,fontSize=11.sp) }
     Row(horizontalArrangement=Arrangement.End,modifier=Modifier.fillMaxWidth()) {
      TextButton(onClick={editing=entry}) { Text("ویرایش",color=Gold) }
      TextButton(onClick={deleting=entry}) { Text("حذف",color=Color(0xFFFF7777)) }
     }
    }
   }
  }
  if(error.isNotBlank()) item { Text(error,color=Color(0xFFFF7777),fontSize=12.sp) }
  item { Spacer(Modifier.height(12.dp)) }
 }
 viewing?.let { entry ->
  AlertDialog(onDismissRequest={viewing=null},containerColor=Panel,
   title={Text("جزئیات تراکنش",color=Gold,fontWeight=FontWeight.Bold)},
   text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
    Text("نوع: "+if(entry.kind==PersonalEntryKind.DEBT) "ثبت بدهی" else "بازپرداخت",color=Gold)
    Text("بدهکار: "+entry.fromPersonId,color=Color.White)
    Text("طلبکار: "+entry.toPersonId,color=Color.White)
    Text("مبلغ: "+money(entry.amount.value)+" تومان",color=Color.White,fontWeight=FontWeight.Bold)
    Text("تاریخ ثبت: "+persianDateTime(entry.createdAtEpochMillis),color=Muted)
    if(entry.kind==PersonalEntryKind.DEBT) Text("تاریخ سررسید: "+(entry.dueDateEpochDay?.let(::persianDateOnly) ?: "تعیین نشده"),color=Gold)
    if(entry.note.isNotBlank()) Text("توضیحات: "+entry.note,color=Muted)
   }},
   confirmButton={TextButton(onClick={viewing=null}){Text("بستن",color=Gold)}}
  )
 }
 if(debtDialog) TransactionDialog("ثبت بدهی جدید","ثبت بدهی",{debtDialog=false}) { debtor,creditor,amount,note,dueDateEpochDay ->
  onAddDebt(debtor,creditor,amount,note,dueDateEpochDay); debtDialog=false
 }
 if(payDialog) TransactionDialog("ثبت بازپرداخت","ثبت پرداخت",{payDialog=false},true) { debtor,creditor,amount,note,_ ->
  onRepay(debtor,creditor,amount,note); payDialog=false
 }
 editing?.let { entry ->
  PersonalEntryEditDialog(entry,onDismiss={editing=null}) { amount,note,dueDateEpochDay ->
   scope.launch {
    try { onUpdateEntry(entry.id,entry.kind,amount,note,dueDateEpochDay); editing=null;error="" }
    catch(e:Exception) { error=if(entry.kind==PersonalEntryKind.DEBT) "مبلغ بدهی نمی‌تواند کمتر از بازپرداخت‌های ثبت‌شده باشد." else "مبلغ بازپرداخت از مانده قابل پرداخت بیشتر است." }
   }
  }
 }
 deleting?.let { entry ->
  AlertDialog(onDismissRequest={deleting=null},containerColor=Panel,
   title={Text("حذف تراکنش",color=Gold)},
   text={Text(if(entry.kind==PersonalEntryKind.DEBT) "با حذف این بدهی، بازپرداخت‌های مربوط به آن نیز حذف می‌شوند. ادامه می‌دهی؟" else "این بازپرداخت حذف و مبلغ آن دوباره به بدهی باز اضافه می‌شود. ادامه می‌دهی؟",color=Color.White)},
   confirmButton={TextButton(onClick={
    scope.launch { try { onDeleteEntry(entry.id,entry.kind);deleting=null;error="" } catch(e:Exception) { error="حذف تراکنش انجام نشد.";deleting=null } }
   }){Text("حذف",color=Color(0xFFFF7777))}},
   dismissButton={TextButton(onClick={deleting=null}){Text("انصراف",color=Muted)}}
  )
 }
}

@Composable
private fun PersonalEntryEditDialog(
 entry:PersonalDebtEntry,
 onDismiss:()->Unit,
 onSave:suspend (Long,String,Long?)->Unit
) {
 val context=androidx.compose.ui.platform.LocalContext.current
 var amount by remember(entry.id) { mutableStateOf(entry.amount.value.toString()) }
 var note by remember(entry.id) { mutableStateOf(entry.note) }
 var dueDateEpochDay by remember(entry.id) { mutableStateOf(entry.dueDateEpochDay) }
 var error by remember { mutableStateOf("") }
 var saving by remember { mutableStateOf(false) }
 val scope=rememberCoroutineScope()
 AlertDialog(onDismissRequest=onDismiss,containerColor=Panel,
  title={Text("ویرایش "+if(entry.kind==PersonalEntryKind.DEBT) "بدهی" else "بازپرداخت",color=Gold)},
  text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
   OutlinedTextField(amount,{amount=it.filter(Char::isDigit);error=""},label={Text("مبلغ به تومان")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),singleLine=true)
   OutlinedTextField(note,{note=it},label={Text("توضیحات")},singleLine=true)
   if(entry.kind==PersonalEntryKind.DEBT) {
    OutlinedButton(onClick={
     val today=LocalDate.now()
     DatePickerDialog(context,{_,year,month,day -> dueDateEpochDay=LocalDate.of(year,month+1,day).toEpochDay()},today.year,today.monthValue-1,today.dayOfMonth).apply {
      datePicker.minDate=today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
     }.show()
    },modifier=Modifier.fillMaxWidth()) { Text(dueDateEpochDay?.let { "سررسید: "+persianDateOnly(it)+" · تغییر تاریخ" } ?: "انتخاب تاریخ سررسید (اختیاری)",color=Gold) }
    if(dueDateEpochDay!=null) TextButton(onClick={dueDateEpochDay=null}) { Text("حذف تاریخ سررسید",color=Muted) }
   }
   if(error.isNotBlank()) Text(error,color=Color(0xFFFF7777),fontSize=12.sp)
  }},
  confirmButton={TextButton(enabled=!saving,onClick={
   val value=amount.toLongOrNull()
   if(value==null||value<=0L) error="مبلغ معتبر وارد کن."
   else { saving=true;scope.launch { try { onSave(value,note.trim(),if(entry.kind==PersonalEntryKind.DEBT) dueDateEpochDay else null) } catch(e:Exception) { error="ذخیره تغییرات انجام نشد." } finally { saving=false } } }
  }){Text(if(saving) "در حال ذخیره..." else "ذخیره تغییرات",color=Gold)}},
  dismissButton={TextButton(onClick=onDismiss){Text("انصراف",color=Muted)}}
 )
}

@Composable
private fun TransactionDialog(title:String, action:String, dismiss:()->Unit, repayment:Boolean=false, save:suspend (String,String,Long,String,Long?)->Unit) {
 val context = androidx.compose.ui.platform.LocalContext.current
 var debtor by remember { mutableStateOf("") }
 var creditor by remember { mutableStateOf("") }
 var amount by remember { mutableStateOf("") }
 var note by remember { mutableStateOf("") }
 var dueDateEpochDay by remember { mutableStateOf<Long?>(null) }
 var error by remember { mutableStateOf("") }
 var saving by remember { mutableStateOf(false) }
 val scope = rememberCoroutineScope()
 AlertDialog(onDismissRequest=dismiss,containerColor=Panel,
  title={Text(title,color=Gold,fontWeight=FontWeight.Bold)},
  text={
   Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
    OutlinedTextField(debtor,{debtor=it;error=""},label={Text("نام بدهکار")},singleLine=true)
    OutlinedTextField(creditor,{creditor=it;error=""},label={Text("نام طلبکار")},singleLine=true)
    OutlinedTextField(amount,{amount=it.filter(Char::isDigit);error=""},label={Text("مبلغ به تومان")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),singleLine=true)
    OutlinedTextField(note,{note=it},label={Text("توضیحات (اختیاری)")},singleLine=true)
    if(!repayment) {
     OutlinedButton(onClick={
      val today=LocalDate.now()
      DatePickerDialog(context,{_,year,month,day -> dueDateEpochDay=LocalDate.of(year,month+1,day).toEpochDay()},today.year,today.monthValue-1,today.dayOfMonth).apply {
       datePicker.minDate=today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
      }.show()
     },modifier=Modifier.fillMaxWidth()) { Text(dueDateEpochDay?.let { "سررسید: "+persianDateOnly(it)+" · تغییر تاریخ" } ?: "انتخاب تاریخ سررسید (اختیاری)",color=Gold) }
     if(dueDateEpochDay!=null) TextButton(onClick={dueDateEpochDay=null}) { Text("حذف تاریخ سررسید",color=Muted) }
    }
    if(repayment) Text("بازپرداخت فقط تا سقف بدهی باز مجاز است.",color=Muted,fontSize=11.sp)
    if(error.isNotBlank()) Text(error,color=Color(0xFFFF7777),fontSize=12.sp)
   }
  },
  confirmButton={TextButton(enabled=!saving,onClick={
   val value=amount.toLongOrNull()
   when {
    debtor.isBlank()||creditor.isBlank()->error="نام هر دو نفر را وارد کن."
    debtor.trim()==creditor.trim()->error="بدهکار و طلبکار باید متفاوت باشند."
    value==null||value<=0L->error="مبلغ معتبر و بیشتر از صفر وارد کن."
    else->{
      saving=true
      scope.launch {
       try {
        save(debtor.trim(),creditor.trim(),value,note.trim(),if(repayment) null else dueDateEpochDay)
       } catch(e:Exception) {
        error=when {
         e.message?.contains("exceeds",true)==true -> "مبلغ بازپرداخت از بدهی باقی‌مانده بیشتر است."
         e.message?.contains("not found",true)==true -> "برای این دو نفر بدهی بازی پیدا نشد."
         else -> "ذخیره انجام نشد؛ اطلاعات را بررسی کن."
        }
       } finally { saving=false }
      }
     }
   }
  }){Text(if(saving) "در حال ذخیره..." else action,color=Gold)}},
  dismissButton={TextButton(onClick=dismiss){Text("انصراف",color=Muted)}}
 )
}

@Composable
private fun LedgerCard(title:String,amount:Long,subtitle:String,note:String="") {
 Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(16.dp),modifier=Modifier.fillMaxWidth()) {
  Column(Modifier.padding(15.dp)) {
   Text(title,color=Color.White,fontWeight=FontWeight.SemiBold)
   Spacer(Modifier.height(5.dp))
   Text(subtitle+": "+money(amount)+" تومان",color=Gold,fontWeight=FontWeight.Bold)
   if(note.isNotBlank()) Text(note,color=Muted,fontSize=12.sp)
  }
 }
}

private fun persianDateTime(timestamp: Long): String {
 val calendar = Calendar.getInstance().apply { timeInMillis = timestamp }
 val gy = calendar.get(Calendar.YEAR)
 val gm = calendar.get(Calendar.MONTH) + 1
 val gd = calendar.get(Calendar.DAY_OF_MONTH)
 val gMonthDays = intArrayOf(0,31,if (gy % 4 == 0 && (gy % 100 != 0 || gy % 400 == 0)) 29 else 28,31,30,31,30,31,31,30,31,30,31)
 var gy2 = if (gm > 2) gy + 1 else gy
 var days = 355666 + 365 * gy + (gy2 + 3) / 4 - (gy2 + 99) / 100 + (gy2 + 399) / 400 + gd
 for (i in 1 until gm) days += gMonthDays[i]
 var jy = -1595 + 33 * (days / 12053)
 days %= 12053
 jy += 4 * (days / 1461)
 days %= 1461
 if (days > 365) {
  jy += (days - 1) / 365
  days = (days - 1) % 365
 }
 val jm: Int
 val jd: Int
 if (days < 186) {
  jm = 1 + days / 31
  jd = 1 + days % 31
 } else {
  jm = 7 + (days - 186) / 30
  jd = 1 + (days - 186) % 30
 }
 val hour = calendar.get(Calendar.HOUR_OF_DAY).toString().padStart(2, '0')
 val minute = calendar.get(Calendar.MINUTE).toString().padStart(2, '0')
 return "%04d/%02d/%02d - %s:%s".format(jy, jm, jd, hour, minute)
}

private fun persianDateOnly(epochDay:Long):String {
 val millis=LocalDate.ofEpochDay(epochDay).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
 return persianDateTime(millis).substringBefore(" - ")
}

private fun money(value:Long):String = value.toString().reversed().chunked(3).joinToString(",").reversed()

@Composable
private fun InfoCard(message:String) {
 Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(16.dp),modifier=Modifier.fillMaxWidth()) {
  Text(message,color=Muted,modifier=Modifier.padding(18.dp),fontSize=13.sp)
 }
}

@Composable
private fun ActionCard(title:String,subtitle:String,action:String) {
 Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(18.dp),modifier=Modifier.fillMaxWidth()) {
  Row(Modifier.padding(18.dp),verticalAlignment=Alignment.CenterVertically) {
   Column(Modifier.weight(1f)) {
    Text(title,color=Color.White,fontWeight=FontWeight.Bold,fontSize=17.sp)
    Spacer(Modifier.height(5.dp)); Text(subtitle,color=Muted,fontSize=12.sp)
   }
   Text(action,color=Gold,fontWeight=FontWeight.Bold,fontSize=12.sp)
  }
 }
}

@Composable
private fun PlaceholderScreen(modifier:Modifier,title:String,subtitle:String) {
 Box(modifier.fillMaxSize().background(Ink).padding(24.dp),contentAlignment=Alignment.Center) {
  Column(horizontalAlignment=Alignment.CenterHorizontally) {
   Text(title,color=Gold,fontWeight=FontWeight.Bold,fontSize=24.sp)
   Spacer(Modifier.height(8.dp)); Text(subtitle,color=Muted,textAlign=TextAlign.Center)
   Spacer(Modifier.height(16.dp)); Text("این بخش در مرحله بعدی توسعه تکمیل می‌شود.",color=Color.White,fontSize=12.sp)
  }
 }
}

@Composable
private fun SyncScreen(client:SupabaseRestClient, localDao:ir.hamkharj.app.data.HamKharjDao, modifier:Modifier=Modifier) {
 val context=androidx.compose.ui.platform.LocalContext.current
 val configStore=remember(context) { SupabaseConfigStore(context) }
 val saved=remember(context) { configStore.load() }
 var projectUrl by remember { mutableStateOf(saved?.projectUrl.orEmpty()) }
 var publishableKey by remember { mutableStateOf(saved?.publishableKey.orEmpty()) }
 var phone by remember { mutableStateOf("") }
 var otp by remember { mutableStateOf("") }
 var displayName by remember { mutableStateOf("") }
 var onlineGroupName by remember { mutableStateOf("") }
 var inviteCode by remember { mutableStateOf("") }
 var generatedInvite by remember { mutableStateOf("") }
 var onlineGroups by remember { mutableStateOf(emptyList<org.json.JSONObject>()) }
 var activeOnlineGroup by remember { mutableStateOf<org.json.JSONObject?>(null) }
 var onlineMembers by remember { mutableStateOf(emptyList<org.json.JSONObject>()) }
 var onlineExpenses by remember { mutableStateOf(emptyList<org.json.JSONObject>()) }
 var onlineExpenseTitle by remember { mutableStateOf("") }
 var onlineExpenseAmount by remember { mutableStateOf("") }
 var onlinePaymentType by remember { mutableStateOf("CASH") }
 var onlineShareMode by remember { mutableStateOf("EQUAL") }
 var onlineCustomSharesText by remember { mutableStateOf("") }
 var onlineDebts by remember { mutableStateOf(emptyList<org.json.JSONObject>()) }
 var selectedDebtPerson by remember { mutableStateOf("") }
 var onlineDebtDirection by remember { mutableStateOf("I_OWE") }
 var onlineDebtAmount by remember { mutableStateOf("") }
 var onlineDebtNote by remember { mutableStateOf("") }
 var onlineDebtDueDate by remember { mutableStateOf("") }
 var onlineRepaymentAmount by remember { mutableStateOf("") }
 var configured by remember { mutableStateOf(client.isConfigured()) }
 var userId by remember { mutableStateOf(client.currentSession()?.userId) }
 var busy by remember { mutableStateOf(false) }
 var otpSent by remember { mutableStateOf(false) }
 var message by remember { mutableStateOf("") }
 var migrationPreview by remember { mutableStateOf<List<Pair<String,Int>>?>(null) }
 val scope=rememberCoroutineScope()
 LaunchedEffect(userId) {
  if(userId!=null) {
   runCatching { onlineGroups=client.loadOnlineGroups() }
   runCatching { onlineDebts=client.loadOnlinePersonalDebts() }
   runCatching { displayName=client.loadMyProfileName() }
  } else {
   onlineGroups=emptyList()
   onlineDebts=emptyList()
  }
 }

 LazyColumn(modifier.fillMaxSize().padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
  item {
   Spacer(Modifier.height(12.dp))
   Text("اتصال و همگام‌سازی",color=Color.White,fontSize=26.sp,fontWeight=FontWeight.Bold)
   Text("اتصال امن حساب هم‌خرج به سرور اختصاصی",color=Muted,fontSize=13.sp)
  }
  item {
   Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(18.dp),modifier=Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
     Text("تنظیمات سرور",color=Gold,fontWeight=FontWeight.Bold,fontSize=16.sp)
     OutlinedTextField(projectUrl,{projectUrl=it;message=""},modifier=Modifier.fillMaxWidth(),label={Text("Supabase Project URL")},placeholder={Text("https://xxxxx.supabase.co")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Uri))
     OutlinedTextField(publishableKey,{publishableKey=it;message=""},modifier=Modifier.fillMaxWidth(),label={Text("Publishable / anon key")},singleLine=true,visualTransformation=PasswordVisualTransformation())
     Button(enabled=!busy && projectUrl.isNotBlank() && publishableKey.isNotBlank(),onClick={
      try { configStore.save(projectUrl,publishableKey);configured=true;message="تنظیمات سرور ذخیره شد." }
      catch(e:Exception) { message=e.message ?: "تنظیمات معتبر نیست." }
     },modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColors(containerColor=Gold,contentColor=Ink)) {
      Text("ذخیره تنظیمات سرور")
     }
     Text("فقط Project URL و کلید عمومی را وارد کن؛ هرگز service_role یا secret key را اینجا قرار نده.",color=Muted,fontSize=10.sp)
    }
   }
  }
  item {
   Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(18.dp),modifier=Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
     Text("ورود با شماره موبایل",color=Gold,fontWeight=FontWeight.Bold,fontSize=16.sp)
     if(userId!=null) {
      Text("حساب متصل است",color=Gold,fontWeight=FontWeight.SemiBold)
      Text("شناسه حساب: "+userId!!.take(8)+"…",color=Muted,fontSize=11.sp)
      OutlinedButton(enabled=!busy,onClick={
       busy=true
       scope.launch { try { client.signOut();userId=null;otpSent=false;message="از حساب خارج شدی." } catch(e:Exception) { message="خروج انجام نشد." } finally { busy=false } }
      },modifier=Modifier.fillMaxWidth()) { Text("خروج از حساب",color=Gold) }
     } else {
      OutlinedTextField(phone,{phone=it;message=""},modifier=Modifier.fillMaxWidth(),label={Text("شماره با کد کشور")},placeholder={Text("+989121234567")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone))
      if(otpSent) {
       OutlinedTextField(otp,{otp=it.filter(Char::isDigit);message=""},modifier=Modifier.fillMaxWidth(),label={Text("کد پیامکی")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
       Button(enabled=!busy && otp.isNotBlank(),onClick={
        busy=true
        scope.launch { try { val session=client.verifyPhoneOtp(phone,otp);userId=session.userId;message="ورود موفق بود.";otpSent=false }
         catch(e:Exception) { message=e.message ?: "کد تأیید نامعتبر است." }
         finally { busy=false }
        }
       },modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColors(containerColor=Gold,contentColor=Ink)) { Text(if(busy) "در حال بررسی..." else "تأیید کد و ورود") }
      } else {
       Button(enabled=configured && !busy && phone.isNotBlank(),onClick={
        busy=true
        scope.launch { try { client.sendPhoneOtp(phone);otpSent=true;message="کد تأیید ارسال شد." }
         catch(e:Exception) { message=e.message ?: "ارسال کد انجام نشد." }
         finally { busy=false }
        }
       },modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColors(containerColor=Gold,contentColor=Ink)) { Text(if(busy) "در حال ارسال..." else "ارسال کد پیامکی") }
      }
     }
     if(message.isNotBlank()) Text(message,color=if(message.contains("نشد")||message.contains("نامعتبر")||message.contains("خطا")) Color(0xFFFF7777) else Gold,fontSize=12.sp)
     if(!configured) Text("ابتدا تنظیمات سرور را ذخیره کن. ورود پیامکی به فعال بودن Phone Auth و سرویس پیامک در Supabase نیاز دارد.",color=Muted,fontSize=11.sp)
    }
   }
  }
  if(userId!=null) {
   item {
    Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(18.dp),modifier=Modifier.fillMaxWidth()) {
     Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
      Text("بررسی انتقال اطلاعات قبلی",color=Gold,fontWeight=FontWeight.Bold,fontSize=16.sp)
      Text("ابتدا تعداد داده‌های گوشی بررسی می‌شود. هیچ داده‌ای در این مرحله ارسال یا تغییر نمی‌کند.",color=Muted,fontSize=11.sp)
      Button(enabled=!busy,onClick={
       busy=true
       scope.launch { try {
        migrationPreview=listOf(
         "افراد محلی" to localDao.countLocalPeople(),
         "گروه‌های محلی" to localDao.countLocalGroups(),
         "اعضای گروه‌ها" to localDao.countLocalGroupMembers(),
         "هزینه‌های گروهی" to localDao.countLocalGroupExpenses(),
         "سهم‌های هزینه" to localDao.countLocalExpenseShares(),
         "بدهی‌های شخصی" to localDao.countLocalDebts(),
         "بازپرداخت‌ها" to localDao.countLocalDebtPayments()
        )
        message="پیش‌نمایش اطلاعات محلی آماده شد؛ هنوز چیزی منتقل نشده است."
       } catch(e:Exception) { message=e.message ?: "بررسی اطلاعات انجام نشد." }
       finally { busy=false } }
      },modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColors(containerColor=Gold,contentColor=Ink)) { Text("محاسبه پیش‌نمایش انتقال") }
      migrationPreview?.forEach { (label,count) ->
       Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
        Text(label,color=Color.White,fontSize=12.sp)
        Text(count.toString(),color=Gold,fontWeight=FontWeight.Bold)
       }
      }
      if(migrationPreview!=null) {
       Divider(color=Color.DarkGray)
       Text("وضعیت: آماده‌سازی، نه انتقال",color=Gold,fontWeight=FontWeight.SemiBold,fontSize=12.sp)
       Text("اعضای قدیمی گوشی فقط نام و شناسه محلی دارند؛ تا وقتی هر شخص حساب واقعی خودش را تأیید و به آن عضو متصل نکند، انتقال هزینه‌ها و بدهی‌ها به سرور امن نیست. بنابراین این نسخه عمداً هیچ عضو یا تراکنشی را خودکار به حساب فعلی نسبت نمی‌دهد.",color=Muted,fontSize=11.sp)
       Text("برای جلوگیری از انتقال اشتباه یا تکراری، انتقال نهایی پس از اتصال هویت اعضا و اجرای تست روی پروژه Supabase واقعی انجام می‌شود.",color=Muted,fontSize=11.sp)
      }
     }
    }
   }
   item {
    Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(18.dp),modifier=Modifier.fillMaxWidth()) {
     Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
      Text("پروفایل آنلاین",color=Gold,fontSize=16.sp,fontWeight=FontWeight.Bold)
      OutlinedTextField(displayName,{displayName=it},modifier=Modifier.fillMaxWidth(),label={Text("نام نمایشی شما")},singleLine=true)
      OutlinedButton(enabled=!busy && displayName.trim().length>=2,onClick={
       busy=true
       scope.launch { try { client.saveMyProfileName(displayName);onlineMembers=activeOnlineGroup?.let { client.loadOnlineGroupMembers(it.optString("id")) } ?: onlineMembers;message="نام نمایشی ذخیره شد." }
        catch(e:Exception) { message=e.message ?: "ذخیره نام انجام نشد." } finally { busy=false } }
      },modifier=Modifier.fillMaxWidth()) { Text("ذخیره نام",color=Gold) }
      Divider(color=Color.DarkGray)
      Text("گروه‌های آنلاین",color=Gold,fontSize=16.sp,fontWeight=FontWeight.Bold)
      OutlinedTextField(onlineGroupName,{onlineGroupName=it},modifier=Modifier.fillMaxWidth(),label={Text("نام گروه جدید")},singleLine=true)
      Button(enabled=!busy && onlineGroupName.isNotBlank(),onClick={
       busy=true
       scope.launch { try {
        client.createOnlineGroup(onlineGroupName).also { onlineGroupName="";onlineGroups=client.loadOnlineGroups();message="گروه آنلاین ساخته شد." }
       } catch(e:Exception) { message=e.message ?: "ساخت گروه انجام نشد." } finally { busy=false } }
      },modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColors(containerColor=Gold,contentColor=Ink)) { Text("ساخت گروه آنلاین") }
      if(onlineGroups.isEmpty()) Text("هنوز گروه آنلاینی به این حساب وصل نیست.",color=Muted,fontSize=12.sp)
      onlineGroups.forEach { group ->
       Divider(color=Color.DarkGray)
       Text(group.optString("name"),color=Color.White,fontWeight=FontWeight.SemiBold)
       Text("شناسه: "+group.optString("id"),color=Muted,fontSize=9.sp)
       OutlinedButton(enabled=!busy,onClick={
        busy=true
        scope.launch { try {
         onlineMembers=client.loadOnlineGroupMembers(group.optString("id"))
         onlineExpenses=client.loadOnlineExpenses(group.optString("id"))
         activeOnlineGroup=group
         message="اطلاعات گروه دریافت شد."
        } catch(e:Exception) { message=e.message ?: "بارگذاری گروه انجام نشد." } finally { busy=false } }
       },modifier=Modifier.fillMaxWidth()) { Text("بازکردن و مشاهده هزینه‌ها",color=Gold) }
       OutlinedButton(enabled=!busy,onClick={
        busy=true
        scope.launch { try { generatedInvite=client.createInvite(group.optString("id"));message="کد دعوت ساخته شد." }
         catch(e:Exception) { message=e.message ?: "ساخت کد دعوت انجام نشد." } finally { busy=false } }
       },modifier=Modifier.fillMaxWidth()) { Text("ساخت کد دعوت برای این گروه",color=Gold) }
      }
      if(generatedInvite.isNotBlank()) {
       Text("کد دعوت:",color=Gold,fontWeight=FontWeight.Bold)
       SelectionContainer { Text(generatedInvite,color=Color.White,fontSize=14.sp) }
       Text("این کد را فقط با اعضای موردنظر به اشتراک بگذار.",color=Muted,fontSize=11.sp)
      }
     }
    }
   }
   item {
    Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(18.dp),modifier=Modifier.fillMaxWidth()) {
     Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
      Text("پیوستن به گروه با کد دعوت",color=Gold,fontSize=16.sp,fontWeight=FontWeight.Bold)
      OutlinedTextField(inviteCode,{inviteCode=it.trim()},modifier=Modifier.fillMaxWidth(),label={Text("کد دعوت ۳۶ کاراکتری")},singleLine=true)
      Button(enabled=!busy && inviteCode.length==36,onClick={
       busy=true
       scope.launch { try { client.acceptInvite(inviteCode);inviteCode="";onlineGroups=client.loadOnlineGroups();message="با موفقیت به گروه پیوستی." }
        catch(e:Exception) { message=e.message ?: "پذیرش دعوت انجام نشد." } finally { busy=false } }
      },modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColors(containerColor=Gold,contentColor=Ink)) { Text("پذیرش دعوت") }
      if(message.isNotBlank()) Text(message,color=if(message.contains("نشد")||message.contains("خطا")) Color(0xFFFF7777) else Gold,fontSize=12.sp)
     }
    }
   }
  }
  if(activeOnlineGroup!=null) {
   item {
    Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(18.dp),modifier=Modifier.fillMaxWidth()) {
     Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
      Text("گروه: "+activeOnlineGroup!!.optString("name"),color=Gold,fontWeight=FontWeight.Bold,fontSize=16.sp)
      Text("اعضای گروه",color=Color.White,fontWeight=FontWeight.SemiBold)
      onlineMembers.forEach { member ->
       val memberId=member.optString("user_id")
       Text((member.optString("display_name").ifBlank { "عضو" })+" • "+memberId.take(8),color=Muted,fontSize=11.sp)
      }
      val onlineNetBalances=onlineMembers.associate { it.optString("user_id") to 0L }.toMutableMap()
      onlineExpenses.filter { it.optString("status")=="APPROVED" }.forEach { expense ->
       val payer=expense.optString("paid_by")
       onlineNetBalances[payer]=(onlineNetBalances[payer] ?: 0L)+expense.optLong("total_amount")
       val shares=expense.optJSONArray("expense_shares") ?: org.json.JSONArray()
       for(index in 0 until shares.length()) {
        val share=shares.optJSONObject(index) ?: continue
        val memberId=share.optString("user_id")
        onlineNetBalances[memberId]=(onlineNetBalances[memberId] ?: 0L)-share.optLong("share_amount")
       }
      }
      Text("مانده اعضا (فقط هزینه‌های تأییدشده)",color=Gold,fontWeight=FontWeight.SemiBold)
      onlineMembers.forEach { member ->
       val memberId=member.optString("user_id")
       val net=onlineNetBalances[memberId] ?: 0L
       val label=when { net>0 -> "طلبکار";net<0 -> "بدهکار";else -> "تسویه" }
       Text((member.optString("display_name").ifBlank { "عضو "+memberId.take(8) })+" • "+label+" • "+kotlin.math.abs(net)+" تومان",color=Color.White,fontSize=11.sp)
      }
      Divider(color=Color.DarkGray)
      Text("ثبت هزینه آنلاین",color=Gold,fontWeight=FontWeight.SemiBold)
      OutlinedTextField(onlineExpenseTitle,{onlineExpenseTitle=it},modifier=Modifier.fillMaxWidth(),label={Text("عنوان هزینه")},singleLine=true)
      OutlinedTextField(onlineExpenseAmount,{onlineExpenseAmount=it.filter(Char::isDigit)},modifier=Modifier.fillMaxWidth(),label={Text("مبلغ به تومان")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
      Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
       OutlinedButton(onClick={onlinePaymentType="CASH"}) { Text(if(onlinePaymentType=="CASH") "✓ نقدی" else "نقدی",color=Gold) }
       OutlinedButton(onClick={onlinePaymentType="NON_CASH"}) { Text(if(onlinePaymentType=="NON_CASH") "✓ غیرنقدی" else "غیرنقدی",color=Gold) }
      }
      Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
       OutlinedButton(onClick={onlineShareMode="EQUAL"}) { Text(if(onlineShareMode=="EQUAL") "✓ مساوی" else "مساوی",color=Gold) }
       OutlinedButton(onClick={onlineShareMode="CUSTOM"}) { Text(if(onlineShareMode=="CUSTOM") "✓ دلخواه" else "سهم دلخواه",color=Gold) }
      }
      if(onlineShareMode=="CUSTOM") {
       Text("سهم هر عضو را به ترتیب اعضای نمایش‌داده‌شده وارد کن؛ با ویرگول جدا کن.",color=Muted,fontSize=10.sp)
       Text("ترتیب: "+onlineMembers.joinToString("، ") { it.optString("display_name").ifBlank { it.optString("user_id").take(8) } },color=Muted,fontSize=10.sp)
       OutlinedTextField(onlineCustomSharesText,{onlineCustomSharesText=it.filter { ch -> ch.isDigit() || ch==',' || ch=='،' || ch==' ' }},modifier=Modifier.fillMaxWidth(),label={Text("مثلاً ۵۰۰۰۰، ۳۰۰۰۰")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
      } else {
       Text("هزینه به‌طور مساوی بین اعضای آنلاین تقسیم می‌شود؛ باقیمانده تومان نیز بین اعضای اول پخش می‌شود.",color=Muted,fontSize=10.sp)
      }
      val customShareTokens=onlineCustomSharesText.split(',', '،')
      val parsedCustomShares=customShareTokens.mapNotNull { it.trim().toLongOrNull() }
      val customSharesValid=onlineShareMode!="CUSTOM" || (customShareTokens.size==onlineMembers.size && customShareTokens.all { it.trim().toLongOrNull()!=null } && parsedCustomShares.size==onlineMembers.size && parsedCustomShares.all { it>=0L } && parsedCustomShares.sum()==(onlineExpenseAmount.toLongOrNull() ?: -1L))
      Button(enabled=!busy && onlineExpenseTitle.isNotBlank() && onlineExpenseAmount.toLongOrNull()?.let { it>0 }==true && onlineMembers.isNotEmpty() && customSharesValid,onClick={
       val total=onlineExpenseAmount.toLongOrNull() ?: 0L
       val shares=if(onlineShareMode=="CUSTOM") {
        onlineMembers.mapIndexed { index, member -> member.optString("user_id") to parsedCustomShares[index] }
       } else {
        val base=total/onlineMembers.size
        val remainder=(total%onlineMembers.size).toInt()
        onlineMembers.mapIndexed { index, member -> member.optString("user_id") to (base + if(index<remainder) 1 else 0) }
       }
       busy=true
       scope.launch { try {
        client.createOnlineExpense(activeOnlineGroup!!.optString("id"),onlineExpenseTitle,total,userId!!,onlinePaymentType,shares)
        onlineExpenseTitle="";onlineExpenseAmount="";onlineCustomSharesText="";onlineShareMode="EQUAL"
        onlineExpenses=client.loadOnlineExpenses(activeOnlineGroup!!.optString("id"))
        message="هزینه آنلاین ثبت شد و در انتظار تأیید عضو دیگر است."
       } catch(e:Exception) { message=e.message ?: "ثبت هزینه انجام نشد." } finally { busy=false } }
      },modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColors(containerColor=Gold,contentColor=Ink)) { Text("ثبت هزینه آنلاین") }
      Divider(color=Color.DarkGray)
      Text("تاریخچه هزینه‌ها",color=Gold,fontWeight=FontWeight.SemiBold)
      if(onlineExpenses.isEmpty()) Text("هنوز هزینه‌ای ثبت نشده است.",color=Muted,fontSize=12.sp)
      onlineExpenses.forEach { expense ->
       val status=expense.optString("status")
       val payerName=onlineMembers.firstOrNull { it.optString("user_id")==expense.optString("paid_by") }?.optString("display_name").orEmpty()
       Text(expense.optString("title")+" — "+expense.optLong("total_amount")+" تومان",color=Color.White,fontWeight=FontWeight.SemiBold)
       Text("پرداخت‌کننده: "+payerName.ifBlank { expense.optString("paid_by").take(8) },color=Muted,fontSize=10.sp)
       Text("وضعیت: "+when(status) { "APPROVED"->"تأییدشده";"REJECTED"->"ردشده";else->"در انتظار تأیید" },color=Muted,fontSize=11.sp)
       if(status=="PENDING" && expense.optString("created_by")!=userId) {
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
         OutlinedButton(enabled=!busy,onClick={
          busy=true
          scope.launch { try { client.reviewOnlineExpense(expense.optString("id"),true);onlineExpenses=client.loadOnlineExpenses(activeOnlineGroup!!.optString("id")) }
           catch(e:Exception) { message=e.message ?: "تأیید انجام نشد." } finally { busy=false } }
         },modifier=Modifier.weight(1f)) { Text("تأیید",color=Gold) }
         OutlinedButton(enabled=!busy,onClick={
          busy=true
          scope.launch { try { client.reviewOnlineExpense(expense.optString("id"),false);onlineExpenses=client.loadOnlineExpenses(activeOnlineGroup!!.optString("id")) }
           catch(e:Exception) { message=e.message ?: "رد هزینه انجام نشد." } finally { busy=false } }
         },modifier=Modifier.weight(1f)) { Text("رد",color=Color(0xFFFF7777)) }
        }
       }
       Divider(color=Color.DarkGray)
      }
      Divider(color=Color.DarkGray)
      Text("بدهی و طلب شخصی آنلاین",color=Gold,fontWeight=FontWeight.Bold,fontSize=15.sp)
      Text("طرف حساب را از اعضای همین گروه انتخاب کن. سررسید اختیاری و فقط تاریخ است.",color=Muted,fontSize=10.sp)
      onlineMembers.filter { it.optString("user_id")!=userId }.forEach { member ->
       val memberId=member.optString("user_id")
       OutlinedButton(onClick={selectedDebtPerson=memberId},modifier=Modifier.fillMaxWidth()) {
        Text((if(selectedDebtPerson==memberId) "✓ " else "")+(member.optString("display_name").ifBlank { "عضو" })+" • "+memberId.take(8),color=if(selectedDebtPerson==memberId) Gold else Color.White)
       }
      }
      Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
       OutlinedButton(onClick={onlineDebtDirection="I_OWE"}) { Text(if(onlineDebtDirection=="I_OWE") "✓ من بدهکارم" else "من بدهکارم",color=Gold) }
       OutlinedButton(onClick={onlineDebtDirection="THEY_OWE"}) { Text(if(onlineDebtDirection=="THEY_OWE") "✓ او بدهکار است" else "او بدهکار است",color=Gold) }
      }
      OutlinedTextField(onlineDebtAmount,{onlineDebtAmount=it.filter(Char::isDigit)},modifier=Modifier.fillMaxWidth(),label={Text("مبلغ بدهی به تومان")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
      OutlinedTextField(onlineDebtNote,{onlineDebtNote=it},modifier=Modifier.fillMaxWidth(),label={Text("توضیحات (اختیاری)")},singleLine=true)
      OutlinedTextField(onlineDebtDueDate,{onlineDebtDueDate=it},modifier=Modifier.fillMaxWidth(),label={Text("سررسید اختیاری (YYYY-MM-DD)")},singleLine=true)
      Button(enabled=!busy && selectedDebtPerson.isNotBlank() && onlineDebtAmount.toLongOrNull()?.let { it>0 }==true &&
        (onlineDebtDueDate.isBlank() || onlineDebtDueDate.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))),
       onClick={
        val amount=onlineDebtAmount.toLongOrNull() ?: 0L
        val debtor=if(onlineDebtDirection=="I_OWE") userId!! else selectedDebtPerson
        val creditor=if(onlineDebtDirection=="I_OWE") selectedDebtPerson else userId!!
        busy=true
        scope.launch { try {
         client.createOnlineDebt(debtor,creditor,amount,onlineDebtNote,onlineDebtDueDate.ifBlank { null })
         onlineDebtAmount="";onlineDebtNote="";onlineDebtDueDate=""
         onlineDebts=client.loadOnlinePersonalDebts()
         message="بدهی آنلاین ثبت شد."
        } catch(e:Exception) { message=e.message ?: "ثبت بدهی انجام نشد." } finally { busy=false } }
       },modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColors(containerColor=Gold,contentColor=Ink)) { Text("ثبت بدهی/طلب آنلاین") }
      Text("سوابق بدهی‌های آنلاین",color=Gold,fontWeight=FontWeight.SemiBold)
      if(onlineDebts.isEmpty()) Text("بدهی آنلاین ثبت نشده است.",color=Muted,fontSize=11.sp)
      onlineDebts.forEach { debt ->
       val debtorId=debt.optString("debtor_id")
       val paidArray=debt.optJSONArray("personal_debt_payments") ?: org.json.JSONArray()
       var paid=0L
       for(i in 0 until paidArray.length()) paid+=paidArray.optJSONObject(i)?.optLong("amount",0L) ?: 0L
       val remaining=(debt.optLong("original_amount")-paid).coerceAtLeast(0L)
       Text((if(debtorId==userId) "تو بدهکاری" else "به تو بدهکارند")+" • "+remaining+" تومان",color=Color.White,fontSize=12.sp)
       if(debt.optString("due_date").isNotBlank() && debt.optString("due_date")!="null")
        Text("سررسید: "+debt.optString("due_date"),color=Muted,fontSize=10.sp)
       if(debtorId==userId && remaining>0L) {
        OutlinedTextField(onlineRepaymentAmount,{onlineRepaymentAmount=it.filter(Char::isDigit)},modifier=Modifier.fillMaxWidth(),label={Text("مبلغ بازپرداخت")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
        OutlinedButton(enabled=!busy && onlineRepaymentAmount.toLongOrNull()?.let { it>0 && it<=remaining }==true,onClick={
         busy=true
         scope.launch { try { client.repayOnlineDebt(debt.optString("id"),onlineRepaymentAmount.toLong());onlineRepaymentAmount="";onlineDebts=client.loadOnlinePersonalDebts();message="بازپرداخت ثبت شد." }
          catch(e:Exception) { message=e.message ?: "بازپرداخت انجام نشد." } finally { busy=false } }
        },modifier=Modifier.fillMaxWidth()) { Text("ثبت بازپرداخت",color=Gold) }
       }
       Divider(color=Color.DarkGray)
      }
      OutlinedButton(onClick={activeOnlineGroup=null},modifier=Modifier.fillMaxWidth()) { Text("بستن گروه",color=Gold) }
     }
    }
   }
  }
  item {
   InfoCard("گروه آنلاین، دعوت اعضا، ثبت و تأیید هزینه، بدهی/طلب شخصی و بازپرداخت به سرور متصل شده‌اند. اطلاعات محلی قدیمی هنوز باید با تأیید کاربر منتقل شوند.")
  }
 }
}
