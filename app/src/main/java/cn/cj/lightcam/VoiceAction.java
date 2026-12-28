package cn.cj.lightcam;

/** Classify by action, never let an unrelated word toggle the recorder. */
enum VoiceAction {
    NONE,PHOTO,START,STOP;
    static VoiceAction forState(String hit,boolean recording){
        if(hit==null)return NONE;
        switch(hit){
            case "停止录像":case "结束录像":case "停止录制":case "结束录制":
                return recording?STOP:NONE;
            case "拍视频":case "开始录像":case "开始录制":case "录视频":
                return recording?NONE:START;
            case "拍照":case "拍张照":case "拍一张":case "拍照片":case "笑一个":case "茄子":
                return recording?NONE:PHOTO;
            default:return NONE;
        }
    }
}
