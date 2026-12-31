#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Code {

    Cant,

    Tool,
}

#[derive(Clone, Debug)]
pub struct Error {
    pub code: Code,
    pub msg: String,
}

pub type Res<T> = Result<T, Error>;

impl Error {
    pub fn cant(msg: String) -> Error {
        Error { code: Code::Cant, msg }
    }
    pub fn tool(msg: String) -> Error {
        Error { code: Code::Tool, msg }
    }
    pub fn exit_code(&self) -> u8 {
        match self.code {
            Code::Cant => 10,
            Code::Tool => 1,
        }
    }
}

impl std::fmt::Display for Error {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(&self.msg)
    }
}

#[macro_export]
macro_rules! bail {
    ($($a:tt)*) => { return Err($crate::err::Error::cant(format!($($a)*))) };
}

#[macro_export]
macro_rules! bail_tool {
    ($($a:tt)*) => { return Err($crate::err::Error::tool(format!($($a)*))) };
}
