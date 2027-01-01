package ir.hamkharj.app
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Ink=Color(0xFF090909)
private val Panel=Color(0xFF171717)
private val Gold=Color(0xFFD6B15E)
private val Muted=Color(0xFFB5B0A4)
class MainActivity:ComponentActivity(){
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);setContent{HamKharjApp()}}
}
@Composable private fun HamKharjApp(){
 var selected by remember{mutableIntStateOf(0)}
 MaterialTheme(colorScheme=darkColorScheme(background=Ink,surface=Panel,primary=Gold,onPrimary=Ink,onBackground=Color.White,onSurface=Color.White)){
  Scaffold(containerColor=Ink,bottomBar={
   NavigationBar(containerColor=Panel,contentColor=Gold){
    NavigationBarItem(selected==0,{selected=0},icon={Icon(Icons.Default.AccountBalanceWallet,null)},label={Text("خانه")})
    NavigationBarItem(selected==1,{selected=1},icon={Icon(Icons.Default.Groups,null)},label={Text("گروه‌ها")})
    NavigationBarItem(selected==2,{selected=2},icon={Icon(Icons.Default.Person,null)},label={Text("بدهی‌ها")})
   }
  }){padding->when(selected){
   0->HomeScreen(Modifier.padding(padding))
   1->PlaceholderScreen(Modifier.padding(padding),"گروه‌های من","مدیریت هزینه‌های سفر، خانواده و دوستان")
   else->PlaceholderScreen(Modifier.padding(padding),"حساب بدهی و طلب","ثبت دقیق اینکه چه کسی به چه کسی بدهکار است")
  }}
 }
}
@Composable private fun HomeScreen(modifier:Modifier=Modifier){
 LazyColumn(modifier.fillMaxSize().padding(horizontal=20.dp),verticalArrangement=Arrangement.spacedBy(16.dp)){
  item{
   Spacer(Modifier.height(22.dp))
   Text("HAMKHARJ",color=Gold,fontSize=13.sp,letterSpacing=3.sp,fontWeight=FontWeight.Bold)
   Text("هم‌خرج",color=Color.White,fontSize=32.sp,fontWeight=FontWeight.Bold)
   Text("حساب‌وکتاب شفاف، بدون دردسر",color=Muted,fontSize=14.sp)
  }
  item{Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(22.dp),modifier=Modifier.fillMaxWidth()){
   Column(Modifier.padding(20.dp)){
    Text("نمای کلی حساب‌ها",color=Muted,fontSize=13.sp);Spacer(Modifier.height(12.dp))
    Text("هنوز تراکنشی ثبت نشده",color=Color.White,fontSize=20.sp,fontWeight=FontWeight.SemiBold)
    Text("با ثبت اولین هزینه یا بدهی، وضعیت حساب‌ها اینجا نمایش داده می‌شود.",color=Muted,fontSize=12.sp)
   }
  }}
  item{ActionCard("هزینه گروهی","هزینه سفر یا جمع دوستان را تقسیم کن","ثبت هزینه")}
  item{ActionCard("بدهی و طلب شخصی","حساب دقیق بین خودت و دیگران","ثبت بدهی")}
  item{Text("طراحی اولیه نسخه ۰٫۱",color=Muted,fontSize=11.sp,textAlign=TextAlign.Center,modifier=Modifier.fillMaxWidth().padding(bottom=18.dp))}
 }
}
@Composable private fun ActionCard(title:String,subtitle:String,action:String){
 Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(18.dp),modifier=Modifier.fillMaxWidth()){
  Row(Modifier.padding(18.dp),verticalAlignment=Alignment.CenterVertically){
   Column(Modifier.weight(1f)){Text(title,color=Color.White,fontWeight=FontWeight.Bold,fontSize=17.sp);Spacer(Modifier.height(5.dp));Text(subtitle,color=Muted,fontSize=12.sp)}
   Text(action,color=Gold,fontWeight=FontWeight.Bold,fontSize=12.sp)
  }
 }
}
@Composable private fun PlaceholderScreen(modifier:Modifier,title:String,subtitle:String){
 Box(modifier.fillMaxSize().background(Ink).padding(24.dp),contentAlignment=Alignment.Center){
  Column(horizontalAlignment=Alignment.CenterHorizontally){
   Text(title,color=Gold,fontWeight=FontWeight.Bold,fontSize=24.sp);Spacer(Modifier.height(8.dp))
   Text(subtitle,color=Muted,textAlign=TextAlign.Center);Spacer(Modifier.height(16.dp))
   Text("این بخش در مرحله بعدی توسعه تکمیل می‌شود.",color=Color.White,fontSize=12.sp)
  }
 }
}
