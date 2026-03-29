package com.example.bajeti

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun SignInOrUpView(modifier: Modifier = Modifier) {
    var isSignUp by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically)
    ) {
        Text(
            text = "Bajeti",
            fontWeight = FontWeight.ExtraBold
        )
        Text(
            text = "Smart Money Management",
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = { isSignUp = false },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
                border = if (!isSignUp) null else OutlinedButtonDefaultsBorder
            ) {
                Text("Sign In")
            }
            OutlinedButton(
                onClick = { isSignUp = true },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
                border = if (isSignUp) null else OutlinedButtonDefaultsBorder
            ) {
                Text("Sign Up")
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (isSignUp) {
                    SignUpView()
                } else {
                    SignInView()
                }
            }
        }

        Button(
            onClick = { isSignUp = !isSignUp },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text(if (isSignUp) "Already have an account? Sign in" else "New here? Create account")
        }
    }
}

private val OutlinedButtonDefaultsBorder = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFBDBDBD))
