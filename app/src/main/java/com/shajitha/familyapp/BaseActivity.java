package com.shajitha.familyapp;

import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;

/**
 * Every screen except Home extends this: it shows the title bar with a Back arrow,
 * so navigation looks and works the same everywhere, and draws edge-to-edge (see {@link SystemBars}).
 */
public abstract class BaseActivity extends AppCompatActivity {

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SystemBars.forTitleBarScreen(this); // edge-to-edge on every Android version
    }

    @Override
    public void setContentView(int layoutResID) {
        super.setContentView(layoutResID);
        SystemBars.afterContentView(this);
    }

    @Override
    public void setContentView(android.view.View view) {
        super.setContentView(view);
        SystemBars.afterContentView(this);
    }

    @Override
    protected void onPostCreate(@Nullable Bundle savedInstanceState) {
        super.onPostCreate(savedInstanceState);
        ActionBar actionBar = getSupportActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(true);
        }
    }

    @Override
    public boolean onSupportNavigateUp() {
        getOnBackPressedDispatcher().onBackPressed();
        return true;
    }
}
