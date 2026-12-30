mod engine;

use engine::Doc;
use jni::objects::{JClass, JObjectArray, JString};
use jni::sys::{jintArray, jlong};
use jni::JNIEnv;
use std::panic::{catch_unwind, AssertUnwindSafe};

fn read(env: &mut JNIEnv, array: &JObjectArray, i: i32) -> jni::errors::Result<String> {
    let item = env.get_object_array_element(array, i)?;
    let item = env.auto_local(JString::from(item));
    let text = env.get_string(&item)?.into();
    Ok(text)
}

fn build(env: &mut JNIEnv, fields: [&JObjectArray; 4]) -> jni::errors::Result<Vec<Doc>> {
    let len = env.get_array_length(fields[0])?;
    let mut docs = Vec::with_capacity(len as usize);
    for i in 0..len {
        let name = read(env, fields[0], i)?;
        let pkg = read(env, fields[1], i)?;
        let summary = read(env, fields[2], i)?;
        let categories = read(env, fields[3], i)?;
        docs.push(Doc::new(&name, &pkg, &summary, &categories));
    }
    Ok(docs)
}

#[no_mangle]
pub extern "system" fn Java_com_opensourcefinder_app_ui_NativeSearch_create<'a>(
    mut env: JNIEnv<'a>,
    _class: JClass<'a>,
    names: JObjectArray<'a>,
    packages: JObjectArray<'a>,
    summaries: JObjectArray<'a>,
    categories: JObjectArray<'a>,
) -> jlong {
    catch_unwind(AssertUnwindSafe(|| {
        build(&mut env, [&names, &packages, &summaries, &categories])
            .map(|docs| Box::into_raw(Box::new(docs)) as jlong)
            .unwrap_or(0)
    }))
    .unwrap_or(0)
}

#[no_mangle]
pub extern "system" fn Java_com_opensourcefinder_app_ui_NativeSearch_search<'a>(
    mut env: JNIEnv<'a>,
    _class: JClass<'a>,
    handle: jlong,
    query: JString<'a>,
) -> jintArray {
    catch_unwind(AssertUnwindSafe(|| {
        if handle == 0 {
            return None;
        }
        let docs = unsafe { &*(handle as *const Vec<Doc>) };
        let query: String = env.get_string(&query).ok()?.into();
        let hits = engine::search(docs, &query);
        let out = env.new_int_array(hits.len() as i32).ok()?;
        env.set_int_array_region(&out, 0, &hits).ok()?;
        Some(out.into_raw())
    }))
    .ok()
    .flatten()
    .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_opensourcefinder_app_ui_NativeSearch_destroy<'a>(
    _env: JNIEnv<'a>,
    _class: JClass<'a>,
    handle: jlong,
) {
    if handle != 0 {
        drop(unsafe { Box::from_raw(handle as *mut Vec<Doc>) });
    }
}
