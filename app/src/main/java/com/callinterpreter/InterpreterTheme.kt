package com.callinterpreter

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Light=lightColorScheme(
    primary=Color(0xFF176B69),onPrimary=Color.White,
    primaryContainer=Color(0xFFCBF3EE),onPrimaryContainer=Color(0xFF003B3A),
    secondary=Color(0xFF465F8A),onSecondary=Color.White,
    secondaryContainer=Color(0xFFDCE6FC),onSecondaryContainer=Color(0xFF18345D),
    tertiary=Color(0xFF6D538B),tertiaryContainer=Color(0xFFF0E1FF),onTertiaryContainer=Color(0xFF452666),
    background=Color(0xFFF4F7FA),onBackground=Color(0xFF17272D),
    surface=Color(0xFFFFFFFF),onSurface=Color(0xFF17272D),
    surfaceVariant=Color(0xFFE1E9EB),onSurfaceVariant=Color(0xFF43565D),
    outline=Color(0xFF788B92),outlineVariant=Color(0xFFC9D5D8),
    error=Color(0xFFB3261E),onError=Color.White
)
private val Dark=darkColorScheme(
    primary=Color(0xFF82DCD4),onPrimary=Color(0xFF003735),
    primaryContainer=Color(0xFF144947),onPrimaryContainer=Color(0xFFCBF3EE),
    secondary=Color(0xFFB5C9F0),onSecondary=Color(0xFF1E3556),
    secondaryContainer=Color(0xFF2C4569),onSecondaryContainer=Color(0xFFDCE6FC),
    tertiary=Color(0xFFD9B9F5),tertiaryContainer=Color(0xFF54386E),onTertiaryContainer=Color(0xFFF0E1FF),
    background=Color(0xFF101A20),onBackground=Color(0xFFE1EDF0),
    surface=Color(0xFF19262D),onSurface=Color(0xFFE1EDF0),
    surfaceVariant=Color(0xFF304149),onSurfaceVariant=Color(0xFFBCCDD2),
    outline=Color(0xFF91A4AA),outlineVariant=Color(0xFF44575F),
    error=Color(0xFFFFB4AB),onError=Color(0xFF690005)
)
private val Type=Typography(
    headlineLarge=TextStyle(fontSize=32.sp,lineHeight=38.sp,fontWeight=FontWeight.Bold),
    headlineMedium=TextStyle(fontSize=27.sp,lineHeight=34.sp,fontWeight=FontWeight.SemiBold),
    titleLarge=TextStyle(fontSize=21.sp,lineHeight=28.sp,fontWeight=FontWeight.SemiBold),
    titleMedium=TextStyle(fontSize=17.sp,lineHeight=24.sp,fontWeight=FontWeight.SemiBold),
    bodyLarge=TextStyle(fontSize=16.sp,lineHeight=24.sp),
    bodyMedium=TextStyle(fontSize=14.sp,lineHeight=21.sp),
    labelLarge=TextStyle(fontSize=13.sp,lineHeight=18.sp,fontWeight=FontWeight.Medium)
)
@Composable
internal fun InterpreterTheme(content:@Composable ()->Unit){
    MaterialTheme(colorScheme=if(isSystemInDarkTheme())Dark else Light,typography=Type,
        shapes=Shapes(extraSmall=RoundedCornerShape(8.dp),small=RoundedCornerShape(12.dp),
            medium=RoundedCornerShape(18.dp),large=RoundedCornerShape(24.dp),extraLarge=RoundedCornerShape(30.dp))){
        Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background){content()}
    }
}
@Composable
internal fun SectionHeading(title:String,subtitle:String?=null){
    Column(verticalArrangement=Arrangement.spacedBy(3.dp)){
        Text(title,style=MaterialTheme.typography.titleLarge)
        if(subtitle!=null)Text(subtitle,style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
@Composable
internal fun FeatureTile(title:String,subtitle:String,icon:Int,onClick:()->Unit){
    Card(onClick=onClick,modifier=Modifier.fillMaxWidth(),
        colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)){
        Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)){
            Surface(shape=RoundedCornerShape(12.dp),color=MaterialTheme.colorScheme.secondaryContainer){
                Icon(painterResource(icon),contentDescription=null,modifier=Modifier.padding(12.dp).size(24.dp),tint=MaterialTheme.colorScheme.onSecondaryContainer)
            }
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                Text(title,style=MaterialTheme.typography.titleMedium)
                Text(subtitle,style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(painterResource(R.drawable.ic_ci_chevron),contentDescription=null,modifier=Modifier.size(20.dp))
        }
    }
}
@Composable
internal fun CallStatePanel(title:String,description:String,connected:Boolean){
    Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=if(connected)MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer)){
        Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            Icon(painterResource(R.drawable.ic_ci_call),contentDescription=null,modifier=Modifier.size(32.dp))
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                Text(title,style=MaterialTheme.typography.titleMedium)
                Text(description,style=MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
