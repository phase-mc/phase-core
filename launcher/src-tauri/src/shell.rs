//! Оболочка Windows через COM: общее для ярлыков и корзины.

#[cfg(windows)]
pub use windows_impl::{recycle, wide, with_com};

#[cfg(not(windows))]
pub fn recycle(_: &std::path::Path) -> crate::error::ApiResult<()> {
    Err(crate::error::ApiError::invalid_input("Корзина в этой системе недоступна"))
}

#[cfg(windows)]
mod windows_impl {
    use crate::error::{ApiError, ApiResult, ErrorCode};
    use std::cell::Cell;
    use std::os::windows::ffi::OsStrExt;
    use std::path::Path;
    use std::rc::Rc;
    use windows::core::{implement, Ref, HRESULT, PCWSTR};
    use windows::Win32::Foundation::E_ABORT;
    use windows::Win32::System::Com::{
        CoCreateInstance, CoInitializeEx, CoUninitialize, CLSCTX_INPROC_SERVER, COINIT_APARTMENTTHREADED,
    };
    use windows::Win32::UI::Shell::{
        FileOperation, IFileOperation, IFileOperationProgressSink, IFileOperationProgressSink_Impl, IShellItem,
        SHCreateItemFromParsingName, FOFX_EARLYFAILURE, FOFX_RECYCLEONDELETE, FOF_ALLOWUNDO, FOF_NO_UI,
        TSF_DELETE_RECYCLE_IF_POSSIBLE,
    };

    pub fn wide(s: impl AsRef<std::ffi::OsStr>) -> Vec<u16> {
        s.as_ref().encode_wide().chain(Some(0)).collect()
    }

    /// COM в отдельном потоке: чужая модель потоков не мешает, и освобождается всё вместе с ним.
    pub fn with_com<T: Send>(f: impl FnOnce() -> windows::core::Result<T> + Send) -> windows::core::Result<T> {
        struct Com;
        impl Drop for Com {
            fn drop(&mut self) {
                unsafe { CoUninitialize() }
            }
        }
        std::thread::scope(|s| {
            s.spawn(|| {
                unsafe { CoInitializeEx(None, COINIT_APARTMENTTHREADED) }.ok()?;
                let _com = Com;
                f()
            })
            .join()
            .unwrap_or_else(|e| std::panic::resume_unwind(e))
        })
    }

    /// Переносит файл в корзину без окон. Если оболочка собралась удалить его насовсем
    /// (у диска нет корзины или она выключена), удаление отменяется, и файл остаётся.
    pub fn recycle(path: &Path) -> ApiResult<()> {
        let file = wide(path);
        let result = with_com(|| unsafe {
            let refused = Rc::new(Cell::new(false));
            let op: IFileOperation = CoCreateInstance(&FileOperation, None, CLSCTX_INPROC_SERVER)?;
            op.SetOperationFlags(FOF_ALLOWUNDO | FOF_NO_UI | FOFX_RECYCLEONDELETE | FOFX_EARLYFAILURE)?;
            let item: IShellItem = SHCreateItemFromParsingName(PCWSTR(file.as_ptr()), None)?;
            let sink: IFileOperationProgressSink = OnlyRecycle(refused.clone()).into();
            op.DeleteItem(&item, &sink)?;
            let done = op.PerformOperations();
            if refused.get() {
                return Ok(true);
            }
            done.map(|()| false)
        });
        match result {
            Ok(false) => Ok(()),
            Ok(true) => Err(ApiError::new(ErrorCode::Io, "Корзина для этого диска недоступна: файл оставлен на месте")),
            Err(e) => Err(ApiError::new(ErrorCode::Io, format!("Не удалось перенести в корзину: {e}"))),
        }
    }

    /// Пропускает только удаление в корзину.
    #[implement(IFileOperationProgressSink)]
    struct OnlyRecycle(Rc<Cell<bool>>);

    #[allow(non_snake_case)]
    impl IFileOperationProgressSink_Impl for OnlyRecycle_Impl {
        fn PreDeleteItem(&self, flags: u32, _: Ref<IShellItem>) -> windows::core::Result<()> {
            if flags & TSF_DELETE_RECYCLE_IF_POSSIBLE.0 as u32 != 0 {
                return Ok(());
            }
            self.0.set(true);
            Err(E_ABORT.into())
        }
        fn StartOperations(&self) -> windows::core::Result<()> {
            Ok(())
        }
        fn FinishOperations(&self, _: HRESULT) -> windows::core::Result<()> {
            Ok(())
        }
        fn PreRenameItem(&self, _: u32, _: Ref<IShellItem>, _: &PCWSTR) -> windows::core::Result<()> {
            Ok(())
        }
        fn PostRenameItem(&self, _: u32, _: Ref<IShellItem>, _: &PCWSTR, _: HRESULT, _: Ref<IShellItem>) -> windows::core::Result<()> {
            Ok(())
        }
        fn PreMoveItem(&self, _: u32, _: Ref<IShellItem>, _: Ref<IShellItem>, _: &PCWSTR) -> windows::core::Result<()> {
            Ok(())
        }
        fn PostMoveItem(&self, _: u32, _: Ref<IShellItem>, _: Ref<IShellItem>, _: &PCWSTR, _: HRESULT, _: Ref<IShellItem>) -> windows::core::Result<()> {
            Ok(())
        }
        fn PreCopyItem(&self, _: u32, _: Ref<IShellItem>, _: Ref<IShellItem>, _: &PCWSTR) -> windows::core::Result<()> {
            Ok(())
        }
        fn PostCopyItem(&self, _: u32, _: Ref<IShellItem>, _: Ref<IShellItem>, _: &PCWSTR, _: HRESULT, _: Ref<IShellItem>) -> windows::core::Result<()> {
            Ok(())
        }
        fn PostDeleteItem(&self, _: u32, _: Ref<IShellItem>, _: HRESULT, _: Ref<IShellItem>) -> windows::core::Result<()> {
            Ok(())
        }
        fn PreNewItem(&self, _: u32, _: Ref<IShellItem>, _: &PCWSTR) -> windows::core::Result<()> {
            Ok(())
        }
        fn PostNewItem(&self, _: u32, _: Ref<IShellItem>, _: &PCWSTR, _: &PCWSTR, _: u32, _: HRESULT, _: Ref<IShellItem>) -> windows::core::Result<()> {
            Ok(())
        }
        fn UpdateProgress(&self, _: u32, _: u32) -> windows::core::Result<()> {
            Ok(())
        }
        fn ResetTimer(&self) -> windows::core::Result<()> {
            Ok(())
        }
        fn PauseTimer(&self) -> windows::core::Result<()> {
            Ok(())
        }
        fn ResumeTimer(&self) -> windows::core::Result<()> {
            Ok(())
        }
    }

    #[cfg(test)]
    mod tests {
        use super::*;

        /// Кладёт настоящий файл в корзину пользователя, поэтому только вручную.
        /// `PHASE_RECYCLE_DIR` — папка на другом диске, чтобы проверить и его.
        #[test]
        #[ignore]
        fn a_real_file_goes_to_the_recycle_bin() {
            let d = crate::util::TempDir::new("recycle");
            let dir = std::env::var_os("PHASE_RECYCLE_DIR").map_or_else(|| d.path().to_path_buf(), Into::into);
            let file = dir.join(format!("phase-core-test-{}.png", std::process::id()));
            image::RgbImage::new(1, 1).save(&file).unwrap();
            let result = recycle(&file);
            println!("{result:?}, на месте: {}", file.exists());
            assert_eq!(result.is_ok(), !file.exists());
        }

        /// Папка мира уходит в корзину целиком.
        #[test]
        #[ignore]
        fn a_real_folder_goes_to_the_recycle_bin() {
            let d = crate::util::TempDir::new("recycle-dir");
            let world = d.path().join(format!("phase-core-test-{}", std::process::id()));
            std::fs::create_dir_all(world.join("region")).unwrap();
            std::fs::write(world.join("region/r.0.0.mca"), [0; 4096]).unwrap();
            recycle(&world).unwrap();
            assert!(!world.exists());
        }
    }
}
