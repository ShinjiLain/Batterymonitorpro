package com.bh.monitor;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class TelemetryCollector {
    private static final String FAST_CMD =
        "rd(){ _v=''; [ -r \"$1\" ] && IFS= read -r _v < \"$1\" 2>/dev/null; printf '%s' \"$_v\"; }; " +
        "B=/sys/class/power_supply/battery; M=/sys/class/power_supply/bms; U=/sys/class/power_supply/usb; Q=/sys/class/qcom-battery; " +
        "echo \"B_ST=$(rd $B/status)\"; " +
        "echo \"B_HL=$(rd $B/health)\"; echo \"M_HL=$(rd $M/health)\"; " +
        "echo \"B_VN=$(rd $B/voltage_now)\"; echo \"M_VN=$(rd $M/voltage_now)\"; " +
        "echo \"M_VO=$(rd $M/voltage_ocv)\"; echo \"B_VO=$(rd $B/voltage_ocv)\"; " +
        "echo \"B_VM=$(rd $B/voltage_max_design)\"; echo \"B_VM2=$(rd $B/voltage_max)\"; echo \"M_VM=$(rd $M/voltage_max_design)\"; " +
        "echo \"B_IN=$(rd $B/current_now)\"; echo \"M_IN=$(rd $M/current_now)\"; " +
        "echo \"B_IA=$(rd $B/current_avg)\"; echo \"M_IA=$(rd $M/current_avg)\"; " +
        "echo \"B_CF=$(rd $B/charge_full)\"; echo \"M_CF=$(rd $M/charge_full)\"; echo \"Q_CF=$(rd $Q/charge_full)\"; " +
        "echo \"B_CD=$(rd $B/charge_full_design)\"; echo \"M_CD=$(rd $M/charge_full_design)\"; echo \"Q_CD=$(rd $Q/charge_full_design)\"; " +
        "echo \"B_CN=$(rd $B/charge_counter)\"; echo \"M_CN=$(rd $M/charge_counter)\"; " +
        "echo \"B_CS=$(rd $B/capacity)\"; echo \"M_CS=$(rd $M/capacity)\"; " +
        "echo \"M_CR=$(rd $M/capacity_raw)\"; echo \"B_CR=$(rd $B/capacity_raw)\"; " +
        "echo \"Q_SD=$(rd $Q/soc_decimal)\"; echo \"M_SD=$(rd $M/soc_decimal)\"; echo \"B_SD=$(rd $B/soc_decimal)\"; " +
        "echo \"B_TM=$(rd $B/temp)\"; echo \"M_TM=$(rd $M/temp)\"; " +
        "echo \"B_RS=$(rd $B/resistance)\"; echo \"B_RS2=$(rd $B/resistance_now)\"; echo \"M_RS=$(rd $M/resistance)\"; echo \"M_RS2=$(rd $M/resistance_now)\"; echo \"Q_RS=$(rd $Q/resistance)\"; " +
        "echo \"B_CY=$(rd $B/cycle_count)\"; echo \"M_CY=$(rd $M/cycle_count)\"; echo \"Q_CY=$(rd $Q/cycle_count)\"; " +
        "echo \"B_SOH=$(rd $B/soh)\"; echo \"M_SOH=$(rd $M/soh)\"; echo \"Q_SOH=$(rd $Q/soh)\"; " +
        "echo \"B_ET=$(rd $B/time_to_full_now)\"; echo \"B_ET2=$(rd $B/time_to_full_avg)\"; echo \"M_ET=$(rd $M/time_to_full_now)\"; " +
        "echo \"U_VN=$(rd $U/voltage_now)\"; echo \"U_VM=$(rd $U/voltage_max)\"; " +
        "echo \"U_IN=$(rd $U/current_now)\"; echo \"U_IL=$(rd $U/input_current_limit)\"; " +
        "echo \"CPU_ON=$(rd /sys/devices/system/cpu/online)\"; " +
        "while IFS= read -r _cs; do case \"$_cs\" in cpu[0-9]*) echo \"CPU_S=$_cs\";; esac; done < /proc/stat 2>/dev/null; " +
        "echo \"LOAD=$(rd /proc/loadavg)\"; " +
        "echo \"UPTIME=$(rd /proc/uptime)\"; " +
        "for _p in /sys/devices/system/cpu/cpufreq/policy*; do " +
        "[ -r \"$_p/scaling_cur_freq\" ] && echo \"CPU_P=${_p##*/}|$(rd $_p/scaling_cur_freq)|$(rd $_p/cpuinfo_max_freq)|$(rd $_p/scaling_governor)\"; " +
        "done; " +
        "K=/sys/class/kgsl/kgsl-3d0; " +
        "if [ -d \"$K\" ]; then echo \"GPU=$(rd $K/gpuclk)|$(rd $K/max_gpuclk)|$(rd $K/gpubusy)|$(rd $K/devfreq/governor)\"; fi; " +
        "for _bl in /sys/class/backlight/*; do " +
        "[ -r \"$_bl/brightness\" ] && { echo \"BL=$(rd $_bl/brightness)|$(rd $_bl/max_brightness)\"; break; }; done; " +
        "while IFS= read -r _l; do case \"$_l\" in MemTotal:*|MemAvailable:*|MemFree:*|Buffers:*|Cached:*|SReclaimable:*|Shmem:*|Dirty:*|Writeback:*|SwapTotal:*|SwapFree:*|SwapCached:*) echo \"MI_$_l\";; esac; done < /proc/meminfo 2>/dev/null; " +
        "echo \"SW_INFO=$(awk 'NR>1 {print $1, $3, $4, $5}' /proc/swaps 2>/dev/null)\"; " +
        "if [ -r /sys/block/zram0/mm_stat ]; then echo \"Z_MM=$(rd /sys/block/zram0/mm_stat)\"; echo \"Z_AL=$(rd /sys/block/zram0/comp_algorithm)\"; echo \"Z_DS=$(rd /sys/block/zram0/disksize)\"; fi; " +
        "if [ -r /proc/pressure/memory ]; then while IFS= read -r _l; do echo \"PSI_$_l\"; done < /proc/pressure/memory 2>/dev/null; fi; " +
        "for _d in /sys/block/*; do [ -r \"$_d/stat\" ] || continue; _n=${_d##*/}; case \"$_n\" in loop*|ram*|zram*|dm-*) continue;; esac; echo \"DS=$_n|$(rd $_d/stat)|$(rd $_d/size)|$(rd $_d/queue/logical_block_size)|$(rd $_d/queue/rotational)\"; done; " +
        "echo \"DF_DATA=$(df -Pk /data 2>/dev/null | awk 'NR==2 {print $2, $3, $4, $5}')\"; " +
        "for _x in /sys/class/scsi_device/*/device/* /sys/block/sd*/device/*; do case \"${_x##*/}\" in life_time|pre_eol_info|life_time_estimation_a|life_time_estimation_b) [ -r \"$_x\" ] && echo \"UFS_HEALTH=${_x##*/}|$(rd $_x)\";; esac; done";

    private static final String MED_CMD =
        "rd(){ _v=''; [ -r \"$1\" ] && IFS= read -r _v < \"$1\" 2>/dev/null; printf '%s' \"$_v\"; }; " +
        "for _cp in /sys/devices/system/cpu/cpufreq/policy*; do " +
        "[ -r \"$_cp/stats/time_in_state\" ] || continue; " +
        "while read -r _freq _ticks _rest; do echo \"CPU_T=${_cp##*/}|$_freq|$_ticks\"; done < \"$_cp/stats/time_in_state\"; done; " +
        "B=/sys/class/power_supply/battery; M=/sys/class/power_supply/bms; U=/sys/class/power_supply/usb; Q=/sys/class/qcom-battery; " +
        "echo \"MOD=$(getprop ro.product.model)\"; echo \"DEV=$(getprop ro.product.device)\"; " +
        "_nr=0; for _nf in $B/status $B/voltage_now $B/current_now $B/charge_full $B/charge_full_design $B/charge_counter $B/capacity $B/temp $B/cycle_count $B/resistance $B/technology $M/capacity_raw $M/voltage_ocv $M/resistance_id $M/soh $Q/authentic $Q/battery_type $Q/soc_decimal $Q/soh $U/voltage_now $U/current_now $U/real_type; do [ -r \"$_nf\" ] && _nr=$((_nr+1)); done; echo \"NR=$_nr\"; " +
        "echo \"ID_TC=$(rd $B/technology)\"; echo \"ID_TCM=$(rd $M/technology)\"; " +
        "echo \"ID_BT=$(rd $Q/battery_type)\"; echo \"ID_BTM=$(rd $M/battery_type)\"; echo \"ID_BTB=$(rd $B/battery_type)\"; " +
        "echo \"ID_MF=$(rd $B/manufacturer)\"; echo \"ID_MFM=$(rd $M/manufacturer)\"; " +
        "echo \"ID_MN=$(rd $B/model_name)\"; echo \"ID_MNM=$(rd $M/model_name)\"; " +
        "echo \"ID_SN=$(rd $B/serial_number)\"; echo \"ID_SNM=$(rd $M/serial_number)\"; " +
        "echo \"ID_RI=$(rd $M/resistance_id)\"; echo \"ID_RIB=$(rd $B/resistance_id)\"; echo \"ID_RIQ=$(rd $Q/resistance_id)\"; " +
        "echo \"ID_AU=$(rd $Q/authentic)\"; echo \"ID_AUM=$(rd $M/authentic)\"; echo \"ID_AUB=$(rd $B/authentic)\"; " +
        "echo \"ID_CT=$(rd $B/charge_type)\"; " +
        "echo \"U_ON=$(rd $U/online)\"; echo \"U_PR=$(rd $U/present)\"; echo \"U_RT=$(rd $U/real_type)\"; echo \"Q_RT=$(rd $Q/real_type)\"; " +
        "echo \"U_UT=$(rd $U/usb_type)\"; echo \"U_TP=$(rd $U/type)\"; echo \"U_TCM=$(rd $U/typec_mode)\"; echo \"U_CC=$(rd $U/typec_cc_orientation)\"; echo \"Q_CC=$(rd $Q/cc_orientation)\"; " +
        "echo \"U_PD=$(rd $U/pd_active)\"; echo \"Q_PDV=$(rd $Q/pd_verifed)\"; echo \"Q_PDV2=$(rd $Q/pd_verified)\"; " +
        "echo \"U_PDVM=$(rd $U/pd_voltage_max)\"; echo \"U_PDIM=$(rd $U/pd_current_max)\"; echo \"U_IM=$(rd $U/current_max)\"; " +
        "echo \"Q_QC=$(rd $Q/quick_charge_type)\"; echo \"Q_TX=$(rd $Q/tx_adapter)\"; " +
        "echo \"Q_CTM=$(rd $Q/connector_temp)\"; echo \"Q_UTM=$(rd $Q/usb_temp)\"; echo \"U_TM=$(rd $U/temp)\"; echo \"Q_MO=$(rd $Q/moisture_detected)\"; " +
        "echo \"L_CC=$(rd $B/constant_charge_current_max)\"; echo \"L_CC2=$(rd $B/constant_charge_current)\"; " +
        "echo \"L_CV=$(rd $B/constant_charge_voltage_max)\"; echo \"L_CV2=$(rd $B/constant_charge_voltage)\"; " +
        "echo \"L_IL=$(rd $B/input_current_limit)\"; echo \"L_CL=$(rd $B/charge_control_limit)\"; echo \"L_CLQ=$(rd $Q/charge_control_limit)\"; echo \"L_CLM=$(rd $B/charge_control_limit_max)\"; " +
        "echo \"Q_SUS=$(rd $Q/input_suspend)\"; echo \"B_SUS=$(rd $B/input_suspend)\"; " +
        "echo \"Q_DN=$(rd $Q/charge_done)\"; echo \"Q_DN2=$(rd $Q/battery_charge_done)\"; " +
        "echo \"Q_OK=$(rd $Q/chip_ok)\"; echo \"Q_FC=$(rd $Q/fastcharge_mode)\"; echo \"B_RES=$(rd $B/restricted_charging)\"; " +
        "echo \"Q_WS=$(rd $Q/warm_stop)\"; echo \"Q_NG=$(rd $Q/night_charging)\"; echo \"Q_RV=$(rd $Q/reverse_chg_mode)\"; " +
        "for _ps in /sys/class/power_supply/*; do [ -d \"$_ps\" ] && echo \"PS=${_ps##*/}|$(rd $_ps/type)|$(rd $_ps/online)|$(rd $_ps/voltage_now)|$(rd $_ps/current_now)|$(rd $_ps/temp)\"; done; " +
        "for _tz in /sys/class/thermal/thermal_zone*; do [ -r \"$_tz/temp\" ] && [ -r \"$_tz/type\" ] && echo \"TZ=$(rd $_tz/type)|$(rd $_tz/temp)\"; done; " +
        "AC=/data/adb/vr25/acc-data/config.txt; if [ -r \"$AC\" ]; then echo \"ACC_EXISTS=1\"; grep -E '^(capacity|cooldownRatio|temperature|maxChargingCurrent|maxChargingVoltage|chargingSwitch)=' \"$AC\" 2>/dev/null | sed 's/^/ACC_/'; fi; " +
        "for _ue in /sys/class/power_supply/*/uevent; do [ -r \"$_ue\" ] && grep -E '^POWER_SUPPLY_(NAME|TYPE|TECHNOLOGY|MODEL_NAME|MANUFACTURER|SERIAL_NUMBER|HEALTH|CHARGE_TYPE|CYCLE_COUNT|SOH|RESISTANCE_ID|AUTHENTIC)=' \"$_ue\" 2>/dev/null | sed 's/^/UE_/'; done";

    private static final String SLOW_CMD =
        "echo \"__SEC_WM__\"; wm size 2>/dev/null | tail -n 1; wm density 2>/dev/null | tail -n 1; " +
        "echo \"PRR=$(cat /sys/class/mi_display/disp-DSI-0/dynamic_fps 2>/dev/null || settings get system peak_refresh_rate 2>/dev/null 2>/dev/null)\"; " +
        "echo \"WIFI=$(settings get global wifi_on 2>/dev/null)\"; " +
        "echo \"DATA=$(settings get global mobile_data 2>/dev/null)\"; " +
        "echo \"BT=$(settings get global bluetooth_on 2>/dev/null)\"; " +
        "echo \"AIRP=$(settings get global airplane_mode_on 2>/dev/null)\"; " +
        "echo \"LOC=$(settings get secure location_mode 2>/dev/null)\"; " +
        "echo \"SAVE=$(settings get global low_power 2>/dev/null)\"; " +
        "echo \"TOUT=$(settings get system screen_off_timeout 2>/dev/null)\"; " +
        "echo \"ABRT=$(settings get system screen_brightness_mode 2>/dev/null)\"; " +
        "echo \"HAPT=$(settings get system haptic_feedback_enabled 2>/dev/null)\"; " +
        "echo \"ADB=$(settings get global adb_enabled 2>/dev/null)\"; " +
        "echo \"STAY=$(settings get global stay_on_while_plugged_in 2>/dev/null)\"; " +
        "echo \"DOZED=$(dumpsys deviceidle get deep 2>/dev/null)\"; " +
        "echo \"DOZEL=$(dumpsys deviceidle get light 2>/dev/null)\"; " +
        "echo \"THRM=$(dumpsys thermalservice 2>/dev/null | grep -m1 'Thermal Status:')\"; " +
        "echo \"GAME=$(dumpsys activity activities 2>/dev/null | grep -m1 -E 'mResumedActivity|topResumedActivity')\"; " +
        "echo \"__SEC_DBAT__\"; dumpsys battery 2>/dev/null; " +
        "echo \"__SEC_BSTAT__\"; dumpsys batterystats --charged 2>/dev/null | head -n 450";

    private final RootShell shell;
    private final Map<String, String> fastMap = new HashMap<String, String>();
    private final Map<String, String> medMap = new HashMap<String, String>();
    private final Map<String, String> slowMap = new HashMap<String, String>();
    private final List<String> psLines = new ArrayList<String>();
    private final List<String> tzLines = new ArrayList<String>();
    private final List<String> ueLines = new ArrayList<String>();
    private final Map<String, String> accMap = new LinkedHashMap<String, String>();
    private final List<String> cpuLines = new ArrayList<String>();
    private final List<String> cpuStatLines = new ArrayList<String>();
    private final CpuResidency cpuResidency = new CpuResidency();
    private final List<String> cpuTimeLines = new ArrayList<String>();
    private List<CpuResidency.Policy> cpuResidencyResult = Collections.emptyList();
    private final Map<String, long[]> previousCpuTicks = new HashMap<String, long[]>();
    private final List<String> diskLines = new ArrayList<String>();
    private final List<String> ufsHealthLines = new ArrayList<String>();
    private final Map<Integer, String> pkgMap = new HashMap<Integer, String>();
    private String dumpsysBattery = "";
    private String dumpsysBstat = "";
    private String wmSize = "N/A";
    private String wmDensity = "N/A";
    private boolean packagesLoaded = false;
    private long lastMedAt = 0L;
    private long lastSlowAt = 0L;
    private volatile JSONObject lastSnapshot = new JSONObject();

    public TelemetryCollector(RootShell shell) {
        this.shell = shell;
    }

    public JSONObject getLastSnapshot() {
        return lastSnapshot;
    }

    public void forceSlowRefresh() {
        lastMedAt = 0L;
        lastSlowAt = 0L;
    }

    public synchronized JSONObject poll(boolean forceSlow) {
        long now = System.currentTimeMillis();
        if (!shell.isConnected()) {
            return buildDisconnectedJson();
        }
        String fastOut = shell.exec(FAST_CMD, 3500L);
        if (fastOut.length() > 0) {
            parseFast(fastOut);
        }
        if (forceSlow || lastMedAt == 0L || (now - lastMedAt) >= 2000L) {
            String medOut = shell.exec(MED_CMD, 5000L);
            if (medOut.length() > 0) {
                parseMed(medOut);
                lastMedAt = now;
            }
        }
        if (!packagesLoaded) {
            loadPackages();
        }
        if (forceSlow || lastSlowAt == 0L || (now - lastSlowAt) >= 30000L) {
            String slowOut = shell.exec(SLOW_CMD, 10000L);
            if (slowOut.length() > 0) {
                parseSlow(slowOut);
                lastSlowAt = now;
            }
        }
        JSONObject json = buildJson(now);
        lastSnapshot = json;
        return json;
    }

    private void loadPackages() {
        String out = shell.exec("cat /data/system/packages.list 2>/dev/null", 4000L);
        if (out.length() == 0) {
            return;
        }
        pkgMap.clear();
        String[] lines = out.split("\\n");
        for (int i = 0; i < lines.length; i++) {
            String[] parts = lines[i].trim().split("\\s+");
            if (parts.length >= 2) {
                try {
                    int uid = Integer.parseInt(parts[1]);
                    pkgMap.put(Integer.valueOf(uid), parts[0]);
                } catch (NumberFormatException ignored) {
                }
            }
        }
        packagesLoaded = true;
    }

    private void parseFast(String out) {
        fastMap.clear();
        cpuLines.clear();
        cpuStatLines.clear();
        diskLines.clear();
        ufsHealthLines.clear();
        String[] lines = out.split("\\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            int eq = line.indexOf('=');
            if (eq <= 0) {
                // /proc/meminfo records are emitted as MI_Key: value by FAST_CMD.
                // Preserve the colon in the key because buildJson() requests MI_MemTotal: etc.
                if (line.startsWith("MI_")) {
                    int colon = line.indexOf(':');
                    if (colon > 3) {
                        String k = line.substring(0, colon + 1).trim();
                        String v = line.substring(colon + 1).trim();
                        fastMap.put(k, v);
                    }
                }
                continue;
            }
            String k = line.substring(0, eq).trim();
            String v = line.substring(eq + 1).trim();
            if ("CPU_P".equals(k)) {
                cpuLines.add(v);
            } else if ("CPU_S".equals(k)) {
                cpuStatLines.add(v);
            } else if ("DS".equals(k)) {
                diskLines.add(v);
            } else if ("UFS_HEALTH".equals(k)) {
                ufsHealthLines.add(v);
            } else {
                fastMap.put(k, v);
            }
        }
    }

    private void parseMed(String out) {
        cpuTimeLines.clear();
        psLines.clear();
        tzLines.clear();
        ueLines.clear();
        accMap.clear();
        medMap.put("ACC_EXISTS", "0");
        String[] lines = out.split("\\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (line.startsWith("CPU_T=")) {
                cpuTimeLines.add(line.substring(6));
            } else if (line.startsWith("PS=")) {
                psLines.add(line.substring(3));
            } else if (line.startsWith("TZ=")) {
                tzLines.add(line.substring(3));
            } else if (line.startsWith("UE_")) {
                ueLines.add(line.substring(3));
            } else if (line.startsWith("ACC_") && !line.startsWith("ACC_EXISTS=")) {
                String rest = line.substring(4);
                int eq = rest.indexOf('=');
                if (eq > 0) {
                    accMap.put(rest.substring(0, eq), rest.substring(eq + 1).trim());
                }
            } else {
                int eq = line.indexOf('=');
                if (eq > 0) {
                    medMap.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
                }
            }
        }
        cpuResidencyResult = cpuResidency.update(cpuTimeLines, System.nanoTime() / 1_000_000L);
    }

    private void parseSlow(String out) {
        String[] lines = out.split("\\n");
        String section = "KV";
        StringBuilder db = new StringBuilder();
        StringBuilder bs = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if ("__SEC_WM__".equals(line)) {
                section = "WM";
                continue;
            } else if ("__SEC_DBAT__".equals(line)) {
                section = "DBAT";
                continue;
            } else if ("__SEC_BSTAT__".equals(line)) {
                section = "BSTAT";
                continue;
            }
            if ("WM".equals(section)) {
                if (line.contains("size:")) {
                    wmSize = line.substring(line.indexOf(':') + 1).trim();
                } else if (line.contains("density:")) {
                    wmDensity = line.substring(line.indexOf(':') + 1).trim();
                } else if (line.contains("=")) {
                    section = "KV";
                    int eq = line.indexOf('=');
                    slowMap.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
                }
            } else if ("DBAT".equals(section)) {
                db.append(line).append('\n');
            } else if ("BSTAT".equals(section)) {
                bs.append(line).append('\n');
            } else {
                int eq = line.indexOf('=');
                if (eq > 0) {
                    slowMap.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
                }
            }
        }
        dumpsysBattery = db.toString().trim();
        dumpsysBstat = bs.toString().trim();
    }

    private JSONArray cpuResidencyJson() throws JSONException {
        JSONArray policies = new JSONArray();
        for (CpuResidency.Policy policy : cpuResidencyResult) {
            JSONObject item = new JSONObject();
            item.put("name", policy.name);
            item.put("intervalMs", policy.intervalMs);
            JSONArray bins = new JSONArray();
            for (CpuResidency.Bin bin : policy.bins) {
                JSONObject value = new JSONObject();
                value.put("mhz", bin.khz / 1000.0);
                value.put("percent", bin.percent);
                bins.put(value);
            }
            item.put("bins", bins);
            policies.put(item);
        }
        return policies;
    }

    private String pick(Map<String, String> map, String... keys) {
        for (int i = 0; i < keys.length; i++) {
            String v = map.get(keys[i]);
            if (v != null && v.length() > 0 && !"null".equals(v)) {
                return v;
            }
        }
        return "";
    }

    private String pickNonZero(Map<String, String> map, String... keys) {
        for (int i = 0; i < keys.length; i++) {
            String v = map.get(keys[i]);
            if (v != null && v.length() > 0 && !"0".equals(v) && !"null".equals(v)) {
                return v;
            }
        }
        return "";
    }

    private double parseNum(String s) {
        if (s == null || s.length() == 0) {
            return 0.0;
        }
        StringBuilder sb = new StringBuilder();
        boolean dot = false;
        boolean minus = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') {
                sb.append(c);
            } else if (c == '.' && !dot) {
                dot = true;
                sb.append(c);
            } else if (c == '-' && sb.length() == 0 && !minus) {
                minus = true;
                sb.append(c);
            } else if (sb.length() > 0) {
                break;
            }
        }
        if (sb.length() == 0 || "-".equals(sb.toString()) || ".".equals(sb.toString())) {
            return 0.0;
        }
        try {
            double d = Double.parseDouble(sb.toString());
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                return 0.0;
            }
            return d;
        } catch (NumberFormatException e) {
            return 0.0;
        }
    }

    private String dumpsysField(String key) {
        if (dumpsysBattery.length() == 0) {
            return "";
        }
        String[] lines = dumpsysBattery.split("\\n");
        String prefix = key.toLowerCase(Locale.US) + ":";
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            if (t.toLowerCase(Locale.US).startsWith(prefix)) {
                return t.substring(prefix.length()).trim();
            }
        }
        return "";
    }

    private double toV(double x) {
        if (x <= 0.0) {
            return 0.0;
        }
        if (x > 100000.0) {
            return x / 1000000.0;
        }
        if (x > 100.0) {
            return x / 1000.0;
        }
        return x;
    }

    /**
     * Linux power_supply ABI reports current_now/current_avg/current_max and
     * input_current_limit in microamps, independently of voltage_now units.
     * Do not infer current scale from voltage magnitude or a single current
     * sample: low-current trickle readings can still be valid microamps.
     *
     * Vendor kernels that violate this ABI need an explicit per-device
     * calibration option; silently guessing here can create a 1000x error.
     */
    private double toMa(double microAmps) {
        return microAmps / 1000.0;
    }

    private double toMah(double x) {
        return x > 50000.0 ? x / 1000.0 : x;
    }

    private double parseDurationMin(String s) {
        double m = 0.0;
        Matcher matcher = Pattern.compile("([0-9]+)(d|h|ms|m|s)").matcher(s);
        while (matcher.find()) {
            double val = parseNum(matcher.group(1));
            String unit = matcher.group(2);
            if ("ms".equals(unit)) {
                m += val / 60000.0;
            } else if ("d".equals(unit)) {
                m += val * 1440.0;
            } else if ("h".equals(unit)) {
                m += val * 60.0;
            } else if ("m".equals(unit)) {
                m += val;
            } else if ("s".equals(unit)) {
                m += val / 60.0;
            }
        }
        return m;
    }

    private JSONObject buildDisconnectedJson() {
        JSONObject j = new JSONObject();
        try {
            j.put("mode", "NOROOT");
            j.put("rootOk", false);
            j.put("rootError", shell.getLastError());
            j.put("timestamp", System.currentTimeMillis());
        } catch (JSONException ignored) {
        }
        return j;
    }

    private JSONObject buildJson(long now) {
        JSONObject root = new JSONObject();
        try {
            String status = pick(fastMap, "B_ST");
            if (status.length() == 0) {
                String ds = dumpsysField("status");
                if ("2".equals(ds)) status = "Charging";
                else if ("3".equals(ds)) status = "Discharging";
                else if ("5".equals(ds)) status = "Full";
                else if ("4".equals(ds)) status = "Not charging";
                else status = "Unknown";
            }
            String health = pick(fastMap, "B_HL", "M_HL");
            if (health.length() == 0) health = "N/A";

            String vRawStr = pickNonZero(fastMap, "B_VN", "M_VN");
            if (vRawStr.length() == 0) vRawStr = dumpsysField("voltage");
            String voRawStr = pickNonZero(fastMap, "M_VO", "B_VO", "B_VN");
            String vmRawStr = pickNonZero(fastMap, "B_VM", "B_VM2", "M_VM");
            String iRawStr = pick(fastMap, "B_IN", "M_IN");
            String iaRawStr = pick(fastMap, "B_IA", "M_IA");
            String cfRawStr = pickNonZero(fastMap, "B_CF", "M_CF", "Q_CF");
            String cdRawStr = pickNonZero(fastMap, "B_CD", "M_CD", "Q_CD");
            String cnRawStr = pickNonZero(fastMap, "B_CN", "M_CN");
            if (cnRawStr.length() == 0) cnRawStr = dumpsysField("Charge counter");
            String csRawStr = pick(fastMap, "B_CS", "M_CS");
            if (csRawStr.length() == 0) csRawStr = dumpsysField("level");
            String crRawStr = pick(fastMap, "M_CR", "B_CR");
            String sdRawStr = pick(fastMap, "Q_SD", "M_SD", "B_SD");
            String tmRawStr = pick(fastMap, "B_TM", "M_TM");
            if (tmRawStr.length() == 0) tmRawStr = dumpsysField("temperature");
            String rsRawStr = pickNonZero(fastMap, "B_RS", "B_RS2", "M_RS", "M_RS2", "Q_RS");
            String cyRawStr = pick(fastMap, "B_CY", "M_CY", "Q_CY");
            String sohRawStr = pick(fastMap, "B_SOH", "M_SOH", "Q_SOH");
            String etRawStr = pickNonZero(fastMap, "B_ET", "B_ET2", "M_ET");
            String uvRawStr = pickNonZero(fastMap, "U_VN", "U_VM");
            String uiRawStr = pickNonZero(fastMap, "U_IN", "U_IL");

            double vRaw = parseNum(vRawStr);
            double v = toV(vRaw);
            double vOcv = toV(parseNum(voRawStr));
            double vMax = toV(parseNum(vmRawStr));
            double iMaSigned = toMa(parseNum(iRawStr));
            double iMa = Math.abs(iMaSigned);
            double iA = iMa / 1000.0;
            double iAvgMa = toMa(parseNum(iaRawStr));
            double cFull = toMah(parseNum(cfRawStr));
            double cDes = toMah(parseNum(cdRawStr));
            double cNow = toMah(parseNum(cnRawStr));
            double capSys = parseNum(csRawStr);
            double capRawNum = parseNum(crRawStr);
            double capRawPct = capRawNum > 1000.0 ? capRawNum / 100.0 : (capRawNum > 100.0 ? capRawNum / 10.0 : capRawNum);
            double tempRaw = parseNum(tmRawStr);
            double tempC = Math.abs(tempRaw) > 1000.0 ? tempRaw / 1000.0 : tempRaw / 10.0;
            double rRaw = parseNum(rsRawStr);
            double rOhmSys = rRaw > 0.0 ? (rRaw >= 1000.0 ? rRaw / 1000000.0 : rRaw / 1000.0) : 0.0;
            double uvRaw = parseNum(uvRawStr);
            double usbV = toV(uvRaw);
            double usbA = Math.abs(toMa(parseNum(uiRawStr))) / 1000.0;
            double pIn = usbV * usbA;
            double pBat = v * iA;

            double pctFull = (cFull > 0 && cNow > 0) ? (cNow / cFull) * 100.0 : capSys;
            double pctDesign = (cDes > 0 && cNow > 0) ? (cNow / cDes) * 100.0 : 0.0;
            double soh = (cDes > 0 && cFull > 0) ? (cFull / cDes) * 100.0 : 0.0;
            double deg = soh > 0 ? 100.0 - soh : 0.0;
            double cRate = (cFull > 0 && iMa > 0) ? iMa / cFull : 0.0;
            double etaHrs = 0.0;
            if ("Charging".equals(status) && iMa > 0 && cFull > 0 && cNow > 0 && cFull > cNow) {
                etaHrs = (cFull - cNow) / iMa;
            } else if ("Discharging".equals(status) && iMa > 0 && cNow > 0) {
                etaHrs = cNow / iMa;
            }
            double etRaw = parseNum(etRawStr);
            double etaSysMin = 0.0;
            if (etRaw > 0) {
                double es = etRaw > 100000.0 ? etRaw / 1000.0 : etRaw;
                if (es < 86400.0) {
                    etaSysMin = es / 60.0;
                }
            }

            double dV = (vOcv > 0 && vOcv != v) ? Math.abs(vOcv - v) : 0.0;
            double rOhmOcv = (dV > 0 && iA >= 0.05) ? dV / iA : 0.0;
            double rOhmEff = rOhmSys > 0 ? rOhmSys : rOhmOcv;
            String rSrc = rOhmSys > 0 ? "sysfs" : (rOhmOcv > 0 ? "OCV/I" : "N/A");
            double rMohmEff = rOhmEff * 1000.0;
            double pJoule = rOhmEff > 0 ? iA * iA * rOhmEff : 0.0;
            double jouleLossPct = (pBat > 0 && pJoule > 0) ? (pJoule / pBat) * 100.0 : 0.0;
            double chgLossW = 0.0;
            double chgEffPct = 0.0;
            boolean usbPump = false;
            if ("Charging".equals(status) && pIn > 0 && pBat > 0) {
                if (pIn >= pBat) {
                    chgLossW = pIn - pBat;
                    chgEffPct = (pBat / pIn) * 100.0;
                } else {
                    usbPump = true;
                }
            }

            double vBasis = v > 0 ? v : vOcv;
            double eNowWh = (cNow / 1000.0) * vBasis;
            double eFullWh = (cFull / 1000.0) * vBasis;
            double eDesWh = (cDes / 1000.0) * vBasis;
            double eOcvWh = vOcv > 0 ? (cNow / 1000.0) * vOcv : 0.0;
            double eSoh = (eDesWh > 0 && eFullWh > 0) ? (eFullWh / eDesWh) * 100.0 : 0.0;

            String socDecFmt = "";
            if (sdRawStr.length() > 0) {
                int sdInt = (int) parseNum(sdRawStr);
                socDecFmt = String.format(Locale.US, "%d.%02d%%", (int) capSys, Math.abs(sdInt) % 100);
            }

            root.put("mode", "LIVE");
            root.put("rootOk", true);
            root.put("timestamp", now);
            root.put("uid", shell.getUid());
            root.put("user", shell.getUserName());
            root.put("selinux", shell.getSelinux());
            root.put("sysfsOk", (int) parseNum(pick(medMap, "NR")));
            root.put("model", pick(medMap, "MOD"));
            root.put("device", pick(medMap, "DEV"));
            root.put("status", status);
            root.put("health", health);

            JSONObject cap = new JSONObject();
            cap.put("sys", capSys);
            cap.put("rawPct", capRawPct);
            cap.put("rawStr", crRawStr);
            cap.put("socDec", socDecFmt);
            cap.put("socDecRaw", sdRawStr);
            cap.put("nowMah", cNow);
            cap.put("fullMah", cFull);
            cap.put("designMah", cDes);
            cap.put("pctFull", pctFull);
            cap.put("pctDesign", pctDesign);
            cap.put("usedFullMah", Math.max(0.0, cFull - cNow));
            cap.put("usedDesignMah", Math.max(0.0, cDes - cNow));
            root.put("capacity", cap);

            JSONObject hl = new JSONObject();
            hl.put("soh", soh);
            hl.put("degradation", deg);
            hl.put("lostMah", Math.max(0.0, cDes - cFull));
            hl.put("cycle", cyRawStr.length() > 0 ? cyRawStr : "N/A");
            hl.put("sohNode", sohRawStr);
            root.put("healthDetail", hl);

            JSONObject el = new JSONObject();
            el.put("v", v);
            el.put("vOcv", vOcv);
            el.put("vMax", vMax);
            el.put("dV", dV);
            el.put("iMaSigned", iMaSigned);
            el.put("iMa", iMa);
            el.put("iAvgMa", iAvgMa);
            el.put("hasIAvg", iaRawStr.length() > 0);
            el.put("pW", pBat);
            el.put("vRaw", vRawStr);
            el.put("iRaw", iRawStr);
            root.put("electrical", el);

            JSONObject spd = new JSONObject();
            spd.put("mahPerHr", iMa);
            spd.put("pctPerHr", cRate * 100.0);
            spd.put("cRate", cRate);
            spd.put("etaHrs", etaHrs);
            spd.put("etaSysMin", etaSysMin);
            root.put("speed", spd);

            String tempLbl = tempC < 30 ? "Dingin" : (tempC <= 37 ? "Normal" : (tempC <= 42 ? "Hangat" : "Panas"));
            String rGrade = rMohmEff <= 0 ? "N/A" : (rMohmEff < 80 ? "Sangat Baik" : (rMohmEff <= 150 ? "Normal" : (rMohmEff <= 250 ? "Agak Tinggi" : "Degradasi")));
            JSONObject loss = new JSONObject();
            loss.put("tempC", tempC);
            loss.put("tempLabel", tempLbl);
            loss.put("rOhmSys", rOhmSys);
            loss.put("rOhmOcv", rOhmOcv);
            loss.put("rMohmEff", rMohmEff);
            loss.put("rSrc", rSrc);
            loss.put("rGrade", rGrade);
            loss.put("rRaw", rsRawStr);
            loss.put("pJouleW", pJoule);
            loss.put("jouleLossPct", jouleLossPct);
            loss.put("jouleEffPct", jouleLossPct > 0 ? Math.max(0.0, 100.0 - jouleLossPct) : 0.0);
            loss.put("jouleJPerMin", pJoule * 60.0);
            loss.put("jouleCalPerMin", pJoule * 60.0 / 4.184);
            loss.put("voltSagPct", vOcv > 0 ? (dV / vOcv) * 100.0 : 0.0);
            loss.put("usbV", usbV);
            loss.put("usbA", usbA);
            loss.put("usbW", pIn);
            loss.put("chgLossW", chgLossW);
            loss.put("chgEffPct", chgEffPct);
            loss.put("usbPump", usbPump);

            JSONArray simC = new JSONArray();
            double[] cRates = new double[]{1.0, 2.0, 3.0};
            for (int i = 0; i < cRates.length; i++) {
                double ik = cFull > 0 ? (cRates[i] * cFull) / 1000.0 : 0.0;
                double pj = rOhmEff > 0 ? ik * ik * rOhmEff : 0.0;
                JSONObject o = new JSONObject();
                o.put("c", cRates[i]);
                o.put("a", ik);
                o.put("w", pj);
                o.put("jMin", pj * 60.0);
                simC.put(o);
            }
            loss.put("simJoule", simC);

            JSONArray etaChg = new JSONArray();
            double[] chgRates = new double[]{0.5, 1.0, 2.0, 3.0};
            double remMah = Math.max(0.0, cFull - cNow);
            for (int i = 0; i < chgRates.length; i++) {
                double ic = cFull * chgRates[i];
                JSONObject o = new JSONObject();
                o.put("c", chgRates[i]);
                o.put("ma", ic);
                o.put("remMin", ic > 0 ? (remMah / ic) * 60.0 : 0.0);
                o.put("fullMin", ic > 0 ? (cFull / ic) * 60.0 : 0.0);
                etaChg.put(o);
            }
            loss.put("etaChargeSim", etaChg);

            JSONArray etaDrn = new JSONArray();
            double[] watts = new double[]{1.0, 2.5, 5.0, 8.0, 12.0};
            for (int i = 0; i < watts.length; i++) {
                JSONObject o = new JSONObject();
                o.put("w", watts[i]);
                o.put("hrs", eNowWh > 0 ? eNowWh / watts[i] : 0.0);
                etaDrn.put(o);
            }
            loss.put("etaDrainSim", etaDrn);
            root.put("loss", loss);

            JSONObject idObj = new JSONObject();
            idObj.put("tech", pick(medMap, "ID_TC", "ID_TCM"));
            idObj.put("type", pick(medMap, "ID_BT", "ID_BTM", "ID_BTB"));
            idObj.put("manufacturer", pick(medMap, "ID_MF", "ID_MFM"));
            idObj.put("modelName", pick(medMap, "ID_MN", "ID_MNM"));
            idObj.put("serial", pick(medMap, "ID_SN", "ID_SNM"));
            idObj.put("resId", pick(medMap, "ID_RI", "ID_RIB", "ID_RIQ"));
            idObj.put("authentic", pick(medMap, "ID_AU", "ID_AUM", "ID_AUB"));
            idObj.put("chargeType", pick(medMap, "ID_CT"));
            idObj.put("usbRealType", pick(medMap, "U_RT", "Q_RT", "U_UT"));
            idObj.put("fastChargeMode", pick(medMap, "Q_FC"));
            root.put("identity", idObj);

            JSONObject en = new JSONObject();
            en.put("basisV", vBasis);
            en.put("eNowWh", eNowWh);
            en.put("eOcvWh", eOcvWh);
            en.put("eFullWh", eFullWh);
            en.put("eDesignWh", eDesWh);
            en.put("eLostWh", Math.max(0.0, eDesWh - eFullWh));
            en.put("eSohPct", eSoh);
            en.put("coulombNow", cNow * 3.6);
            en.put("coulombFull", cFull * 3.6);
            en.put("fluxDir", "Charging".equals(status) ? "IN" : ("Discharging".equals(status) ? "OUT" : "IDLE"));
            en.put("mwhPerMin", (pBat / 60.0) * 1000.0);
            root.put("energy", en);

            double pdV = toV(parseNum(pick(medMap, "U_PDVM")));
            double pdIRaw = parseNum(pick(medMap, "U_PDIM", "U_IM"));
            double pdA = pdIRaw >= 10000.0 ? pdIRaw / 1000000.0 : (pdIRaw >= 100.0 ? pdIRaw / 1000.0 : pdIRaw);
            JSONObject usb = new JSONObject();
            usb.put("online", pick(medMap, "U_ON"));
            usb.put("present", pick(medMap, "U_PR"));
            usb.put("realType", pick(medMap, "U_RT", "Q_RT"));
            usb.put("usbType", pick(medMap, "U_UT", "U_TP"));
            usb.put("typecMode", pick(medMap, "U_TCM"));
            usb.put("ccOrientation", pick(medMap, "U_CC", "Q_CC"));
            usb.put("pdActive", pick(medMap, "U_PD"));
            usb.put("pdVerified", pick(medMap, "Q_PDV", "Q_PDV2"));
            usb.put("qcType", pick(medMap, "Q_QC"));
            usb.put("txAdapter", pick(medMap, "Q_TX"));
            usb.put("pdMaxV", pdV);
            usb.put("pdMaxA", pdA);
            usb.put("pdMaxW", pdV * pdA);
            usb.put("connTemp", pick(medMap, "Q_CTM", "Q_UTM", "U_TM"));
            usb.put("moisture", pick(medMap, "Q_MO"));
            JSONArray psArr = new JSONArray();
            for (int i = 0; i < psLines.size(); i++) {
                String[] f = psLines.get(i).split("\\|", -1);
                if (f.length >= 6) {
                    JSONObject o = new JSONObject();
                    o.put("name", f[0]);
                    o.put("type", f[1]);
                    o.put("online", f[2]);
                    o.put("v", f[3]);
                    o.put("i", f[4]);
                    o.put("t", f[5]);
                    psArr.put(o);
                }
            }
            usb.put("powerSupplies", psArr);
            root.put("usb", usb);

            double maxChgI = toMa(parseNum(pick(medMap, "L_CC", "L_CC2")));
            double maxChgV = toV(parseNum(pick(medMap, "L_CV", "L_CV2")));
            double inLim = toMa(parseNum(pick(medMap, "L_IL", "U_IL")));
            String suspendVal = pick(medMap, "Q_SUS", "B_SUS");
            JSONObject lim = new JSONObject();
            lim.put("maxChgIMa", maxChgI);
            lim.put("maxChgV", maxChgV);
            lim.put("inLimitMa", inLim);
            lim.put("ctrlLimit", pick(medMap, "L_CL", "L_CLQ"));
            lim.put("ctrlLimitMax", pick(medMap, "L_CLM"));
            lim.put("suspend", suspendVal);
            lim.put("chargeDone", pick(medMap, "Q_DN", "Q_DN2"));
            lim.put("chipOk", pick(medMap, "Q_OK"));
            lim.put("authentic", pick(medMap, "ID_AU", "ID_AUM"));
            lim.put("fastChg", pick(medMap, "Q_FC"));
            lim.put("restricted", pick(medMap, "B_RES"));
            lim.put("warmStop", pick(medMap, "Q_WS"));
            lim.put("nightChg", pick(medMap, "Q_NG"));
            lim.put("reverseChg", pick(medMap, "Q_RV"));
            JSONObject accObj = new JSONObject();
            for (Map.Entry<String, String> e : accMap.entrySet()) {
                accObj.put(e.getKey(), e.getValue());
            }
            lim.put("accConfig", accObj);
            root.put("limits", lim);

            String thrmStatusStr = pick(slowMap, "THRM");
            int thrmCode = (int) parseNum(thrmStatusStr);
            List<double[]> tzVals = new ArrayList<double[]>();
            List<String> tzNames = new ArrayList<String>();
            int tzValid = 0;
            double tzMax = -999.0;
            String tzHot = "N/A";
            double tzMin = 999.0;
            double tzSum = 0.0;
            Pattern interestingTz = Pattern.compile("bat|usb|conn|chg|pmic|skin|quiet|xo_therm|cpu-1|cpuss|prime|gold|silver|gpu|ddr|ufs|wlan|wifi");
            for (int i = 0; i < tzLines.size(); i++) {
                String[] f = tzLines.get(i).split("\\|", -1);
                if (f.length < 2) continue;
                String name = f[0].trim();
                double raw = parseNum(f[1]);
                double c = (raw > 1000 || raw < -1000) ? raw / 1000.0 : ((raw > 200 || raw < -200) ? raw / 10.0 : raw);
                if (c <= 0.0 || c > 140.0) continue;
                tzValid++;
                tzSum += c;
                if (c > tzMax) { tzMax = c; tzHot = name; }
                if (c < tzMin) { tzMin = c; }
                if (interestingTz.matcher(name.toLowerCase(Locale.US)).find()) {
                    tzNames.add(name);
                    tzVals.add(new double[]{tzNames.size() - 1, c});
                }
            }
            Collections.sort(tzVals, new Comparator<double[]>() {
                @Override
                public int compare(double[] a, double[] b) {
                    return Double.compare(b[1], a[1]);
                }
            });
            JSONArray tzTop = new JSONArray();
            int limTz = Math.min(12, tzVals.size());
            for (int i = 0; i < limTz; i++) {
                int idx = (int) tzVals.get(i)[0];
                double c = tzVals.get(i)[1];
                JSONObject o = new JSONObject();
                o.put("name", tzNames.get(idx));
                o.put("tempC", c);
                o.put("dT", c - tempC);
                tzTop.put(o);
            }
            JSONObject therm = new JSONObject();
            therm.put("statusRaw", thrmStatusStr.replace("Thermal Status:", "").trim());
            therm.put("statusCode", thrmCode);
            therm.put("sensorCount", tzValid);
            therm.put("hotspotName", tzHot);
            therm.put("hotspotC", tzValid > 0 ? tzMax : 0.0);
            therm.put("minC", tzValid > 0 ? tzMin : 0.0);
            therm.put("avgC", tzValid > 0 ? tzSum / tzValid : 0.0);
            therm.put("zones", tzTop);
            root.put("thermal", therm);

            JSONObject hw = new JSONObject();
            hw.put("cpuOnline", pick(fastMap, "CPU_ON"));
            String loadRaw = pick(fastMap, "LOAD");
            String[] lp = loadRaw.split("\\s+");
            hw.put("loadAvg", lp.length >= 3 ? lp[0] + " " + lp[1] + " " + lp[2] : loadRaw);
            String upRaw = pick(fastMap, "UPTIME");
            double upSec = parseNum(upRaw);
            int upD = (int) (upSec / 86400);
            int upH = (int) ((upSec % 86400) / 3600);
            int upM = (int) ((upSec % 3600) / 60);
            hw.put("uptime", upD + "h " + upH + "j " + upM + "m");
            JSONArray cpuArr = new JSONArray();
            for (int i = 0; i < cpuLines.size(); i++) {
                String[] f = cpuLines.get(i).split("\\|", -1);
                if (f.length >= 4) {
                    double cur = parseNum(f[1]);
                    double mx = parseNum(f[2]);
                    JSONObject cObj = new JSONObject();
                    cObj.put("name", f[0]);
                    cObj.put("curMhz", cur / 1000.0);
                    cObj.put("maxMhz", mx / 1000.0);
                    cObj.put("gov", f[3]);
                    cObj.put("pct", mx > 0 ? (cur / mx) * 100.0 : 0.0);
                    cpuArr.put(cObj);
                }
            }
            hw.put("cpuClusters", cpuArr);
            hw.put("cpuResidency", cpuResidencyJson());

            JSONArray coreUsage = new JSONArray();
            double usageSum = 0.0;
            int usageCount = 0;
            for (int i = 0; i < cpuStatLines.size(); i++) {
                String[] f = cpuStatLines.get(i).trim().split("\\s+");
                if (f.length < 5) continue;
                String core = f[0];
                long[] ticks = new long[f.length - 1];
                long total = 0L;
                for (int j = 1; j < f.length; j++) {
                    try { ticks[j - 1] = Long.parseLong(f[j]); } catch (NumberFormatException ignored) { ticks[j - 1] = 0L; }
                    total += ticks[j - 1];
                }
                long idle = ticks.length > 4 ? ticks[3] + ticks[4] : ticks[3];
                long[] previous = previousCpuTicks.get(core);
                JSONObject coreObj = new JSONObject();
                coreObj.put("name", core);
                if (previous != null && previous.length >= 4) {
                    long oldTotal = 0L;
                    for (int j = 0; j < previous.length; j++) oldTotal += previous[j];
                    long oldIdle = previous.length > 4 ? previous[3] + previous[4] : previous[3];
                    long deltaTotal = total - oldTotal;
                    long deltaIdle = idle - oldIdle;
                    double pct = deltaTotal > 0L ? (100.0 * (deltaTotal - deltaIdle) / deltaTotal) : -1.0;
                    coreObj.put("usagePct", Math.max(0.0, Math.min(100.0, pct)));
                    if (pct >= 0.0) { usageSum += pct; usageCount++; }
                } else {
                    coreObj.put("usagePct", -1.0);
                }
                coreUsage.put(coreObj);
                previousCpuTicks.put(core, ticks);
            }
            hw.put("cpuCoreUsage", coreUsage);
            hw.put("cpuUsageAvg", usageCount > 0 ? usageSum / usageCount : -1.0);
            hw.put("cpuUsageReady", usageCount > 0);

            String gpuLine = pick(fastMap, "GPU");
            JSONObject gpu = new JSONObject();
            if (gpuLine.length() > 0) {
                String[] gf = gpuLine.split("\\|", -1);
                double gc = gf.length > 0 ? parseNum(gf[0]) : 0.0;
                double gm = gf.length > 1 ? parseNum(gf[1]) : 0.0;
                double gCurMhz = gc > 1000000 ? gc / 1000000.0 : (gc > 1000 ? gc / 1000.0 : gc);
                double gMaxMhz = gm > 1000000 ? gm / 1000000.0 : (gm > 1000 ? gm / 1000.0 : gm);
                double busyPct = 0.0;
                if (gf.length > 2) {
                    String[] bp = gf[2].trim().split("\\s+");
                    if (bp.length >= 2) {
                        double b0 = parseNum(bp[0]);
                        double b1 = parseNum(bp[1]);
                        if (b1 > 0) busyPct = (b0 / b1) * 100.0;
                    }
                }
                gpu.put("curMhz", gCurMhz);
                gpu.put("maxMhz", gMaxMhz);
                gpu.put("busyPct", busyPct);
                gpu.put("gov", gf.length > 3 ? gf[3] : "");
            }
            hw.put("gpu", gpu);

            hw.put("displaySize", wmSize);
            hw.put("displayDpi", wmDensity);
            hw.put("refreshRate", pick(slowMap, "PRR"));
            hw.put("foregroundActivity", pick(slowMap, "GAME"));
            double blPct = 0.0;
            String blLine = pick(fastMap, "BL");
            if (blLine.contains("|")) {
                String[] bf = blLine.split("\\|");
                double bCur = parseNum(bf[0]);
                double bMax = bf.length > 1 ? parseNum(bf[1]) : 0.0;
                if (bMax > 0) blPct = (bCur / bMax) * 100.0;
            }
            hw.put("brightnessPct", blPct);

            double memTotalKb = parseNum(pick(fastMap, "MI_MemTotal:"));
            double memAvailKb = parseNum(pick(fastMap, "MI_MemAvailable:"));
            double memFreeKb = parseNum(pick(fastMap, "MI_MemFree:"));
            double buffersKb = parseNum(pick(fastMap, "MI_Buffers:"));
            double cachedKb = parseNum(pick(fastMap, "MI_Cached:"));
            double reclaimKb = parseNum(pick(fastMap, "MI_SReclaimable:"));
            double shmemKb = parseNum(pick(fastMap, "MI_Shmem:"));
            double dirtyKb = parseNum(pick(fastMap, "MI_Dirty:"));
            double writebackKb = parseNum(pick(fastMap, "MI_Writeback:"));
            double swapCachedKb = parseNum(pick(fastMap, "MI_SwapCached:"));
            double swapTotKb = parseNum(pick(fastMap, "MI_SwapTotal:"));
            double swapFreeKb = parseNum(pick(fastMap, "MI_SwapFree:"));
            double ramUsedKb = Math.max(0.0, memTotalKb - memAvailKb);
            hw.put("ramTotalGb", memTotalKb / 1048576.0);
            hw.put("ramUsedGb", ramUsedKb / 1048576.0);
            hw.put("ramAvailGb", memAvailKb / 1048576.0);
            hw.put("ramAvailMb", memAvailKb / 1024.0);
            hw.put("ramFreeMb", memFreeKb / 1024.0);
            hw.put("ramPct", memTotalKb > 0 ? (ramUsedKb / memTotalKb) * 100.0 : 0.0);
            hw.put("ramBuffersMb", buffersKb / 1024.0);
            hw.put("ramCachedMb", cachedKb / 1024.0);
            hw.put("ramReclaimableMb", reclaimKb / 1024.0);
            hw.put("ramShmemMb", shmemKb / 1024.0);
            hw.put("ramDirtyMb", dirtyKb / 1024.0);
            hw.put("ramWritebackMb", writebackKb / 1024.0);
            hw.put("swapCachedMb", swapCachedKb / 1024.0);
            hw.put("swapTotalGb", swapTotKb / 1048576.0);
            hw.put("swapUsedGb", Math.max(0.0, swapTotKb - swapFreeKb) / 1048576.0);
            hw.put("swapPct", swapTotKb > 0 ? ((swapTotKb - swapFreeKb) / swapTotKb) * 100.0 : 0.0);
            hw.put("swapDevices", pick(fastMap, "SW_INFO"));

            String zAlgRaw = pick(fastMap, "Z_AL");
            String zAlg = "N/A";
            Matcher am = Pattern.compile("\\[([^\\]]+)\\]").matcher(zAlgRaw);
            if (am.find()) zAlg = am.group(1);
            double zDiskGb = parseNum(pick(fastMap, "Z_DS")) / 1073741824.0;
            String zMm = pick(fastMap, "Z_MM");
            double zOrigMb = 0.0, zComprMb = 0.0, zMemMb = 0.0, zSameMb = 0.0, zMaxMb = 0.0, zRatio = 0.0;
            if (zMm.length() > 0) {
                String[] zf = zMm.trim().split("\\s+");
                if (zf.length >= 3) {
                    zOrigMb = parseNum(zf[0]) / 1048576.0;
                    zComprMb = parseNum(zf[1]) / 1048576.0;
                    zMemMb = parseNum(zf[2]) / 1048576.0;
                    if (zf.length > 4) zMaxMb = parseNum(zf[4]) / 1048576.0;
                    if (zf.length > 5) zSameMb = parseNum(zf[5]) * 4096.0 / 1048576.0;
                    if (zMemMb > 0) zRatio = zOrigMb / zMemMb;
                }
            }
            hw.put("zramDiskGb", zDiskGb);
            hw.put("zramAlgo", zAlg);
            hw.put("zramOrigMb", zOrigMb);
            hw.put("zramComprMb", zComprMb);
            hw.put("zramUsedMb", zMemMb);
            hw.put("zramMaxMb", zMaxMb);
            hw.put("zramSameMb", zSameMb);
            hw.put("zramSavedMb", Math.max(0.0, zOrigMb - zMemMb));
            hw.put("zramRatio", zRatio);
            hw.put("psiSome", pick(fastMap, "PSI_some").replace("avg10=", ""));
            hw.put("psiFull", pick(fastMap, "PSI_full").replace("avg10=", ""));

            JSONArray diskJson = new JSONArray();
            double totalReadGb = 0.0, totalWriteGb = 0.0;
            for (int di = 0; di < diskLines.size(); di++) {
                String[] dp = diskLines.get(di).split("\\|", 5);
                if (dp.length < 5) continue;
                String[] st = dp[1].trim().split("\\s+");
                if (st.length < 10) continue;
                double readSectors = parseNum(st[2]);
                double writeSectors = parseNum(st[6]);
                double deviceBytes = parseNum(dp[2]) * 512.0;
                totalReadGb += readSectors * 512.0 / 1073741824.0;
                totalWriteGb += writeSectors * 512.0 / 1073741824.0;
                JSONObject dj = new JSONObject();
                dj.put("name", dp[0]);
                dj.put("capacityGb", deviceBytes / 1073741824.0);
                dj.put("readGb", readSectors * 512.0 / 1073741824.0);
                dj.put("writeGb", writeSectors * 512.0 / 1073741824.0);
                dj.put("readOps", parseNum(st[0]));
                dj.put("writeOps", parseNum(st[4]));
                dj.put("inFlight", parseNum(st[8]));
                dj.put("ioMs", parseNum(st[9]));
                dj.put("logicalBlockSize", parseNum(dp[3]));
                dj.put("rotational", "1".equals(dp[4]));
                diskJson.put(dj);
            }
            hw.put("storageDevices", diskJson);
            hw.put("storageReadGb", totalReadGb);
            hw.put("storageWriteGb", totalWriteGb);
            hw.put("dataFilesystem", pick(fastMap, "DF_DATA"));
            JSONArray ufsJson = new JSONArray();
            for (int ui = 0; ui < ufsHealthLines.size(); ui++) {
                String[] up = ufsHealthLines.get(ui).split("\\|", 2);
                if (up.length == 2) {
                    JSONObject uj = new JSONObject();
                    uj.put("metric", up[0]);
                    uj.put("value", up[1]);
                    ufsJson.put(uj);
                }
            }
            hw.put("ufsHealth", ufsJson);
            root.put("hardware", hw);

            JSONObject net = new JSONObject();
            net.put("wifi", pick(slowMap, "WIFI"));
            net.put("data", pick(slowMap, "DATA"));
            net.put("bt", pick(slowMap, "BT"));
            net.put("airplane", pick(slowMap, "AIRP"));
            net.put("location", pick(slowMap, "LOC"));
            net.put("saver", pick(slowMap, "SAVE"));
            net.put("timeoutMs", (long) parseNum(pick(slowMap, "TOUT")));
            net.put("autoBright", pick(slowMap, "ABRT"));
            net.put("haptic", pick(slowMap, "HAPT"));
            net.put("adb", pick(slowMap, "ADB"));
            net.put("stayOn", pick(slowMap, "STAY"));
            net.put("dozeDeep", pick(slowMap, "DOZED"));
            net.put("dozeLight", pick(slowMap, "DOZEL"));
            root.put("network", net);

            root.put("drain", parseBatterystats());

            double wt = 0.0, ws = 0.0;
            StringBuilder sub = new StringBuilder();
            if (cDes > 0 && cFull > 0) {
                double ss = clamp(soh);
                wt += 40.0; ws += ss * 0.40;
                sub.append(String.format(Locale.US, "SOH:%.0f ", ss));
            }
            double sTemp = clamp(tempC <= 35 ? 100.0 : (tempC <= 45 ? 100.0 - (tempC - 35.0) * 6.0 : 40.0 - (tempC - 45.0) * 8.0));
            wt += 20.0; ws += sTemp * 0.20;
            sub.append(String.format(Locale.US, "T:%.0f ", sTemp));
            if (rMohmEff > 0) {
                double sr = clamp(rMohmEff <= 80 ? 100.0 : (rMohmEff <= 250 ? 100.0 - (rMohmEff - 80.0) * 70.0 / 170.0 : 30.0 - (rMohmEff - 250.0) * 0.2));
                wt += 20.0; ws += sr * 0.20;
                sub.append(String.format(Locale.US, "R:%.0f ", sr));
            }
            double sSoc = capSys >= 50 ? 100.0 : (capSys >= 20 ? 75.0 : (capSys >= 10 ? 45.0 : 20.0));
            wt += 10.0; ws += sSoc * 0.10;
            sub.append(String.format(Locale.US, "S:%.0f ", sSoc));
            if (cFull > 0) {
                double sCr = cRate <= 0.5 ? 100.0 : (cRate <= 1.5 ? 85.0 : (cRate <= 2.5 ? 70.0 : 55.0));
                wt += 10.0; ws += sCr * 0.10;
                sub.append(String.format(Locale.US, "C:%.0f", sCr));
            }
            double totScore = wt > 0 ? (ws * 100.0) / wt : 0.0;
            String grade = totScore >= 92 ? "S" : (totScore >= 85 ? "A+" : (totScore >= 78 ? "A" : (totScore >= 70 ? "B" : (totScore >= 55 ? "C" : "D"))));
            JSONArray warns = new JSONArray();
            if (capSys > 0 && capSys < 15) warns.put("Baterai kritis (" + (int) capSys + "%), segera cas");
            if (tempC >= 40) warns.put(String.format(Locale.US, "Suhu tinggi (%.1f°C), kurangi beban", tempC));
            if (cDes > 0 && cFull > 0 && soh < 85) warns.put(String.format(Locale.US, "Degradasi SOH tinggi (%.2f%%)", soh));
            if (rMohmEff > 180) warns.put(String.format(Locale.US, "R_int tinggi (%.1f mΩ)", rMohmEff));
            if (thrmCode >= 2) warns.put("Thermal throttling aktif (status " + thrmCode + ")");
            if ("1".equals(suspendVal)) warns.put("Bypass / cut-off charging aktif");
            if (memAvailKb > 0 && memAvailKb < 1536000.0) warns.put(String.format(Locale.US, "RAM bebas ketat (%.0f MB)", memAvailKb / 1024.0));
            JSONObject score = new JSONObject();
            score.put("total", totScore);
            score.put("grade", grade);
            score.put("sub", sub.toString().trim());
            score.put("weightSum", (int) wt);
            score.put("warnings", warns);
            root.put("score", score);

            root.put("rawDump", buildRawDump());
        } catch (JSONException ignored) {
        }
        return root;
    }

    private JSONObject parseBatterystats() throws JSONException {
        JSONObject dr = new JSONObject();
        double tbm = 0.0, som = 0.0, cap = 0.0;
        int pon = 0, poff = 0, pdoz = 0, pl = 0, pu = 0;
        String capLine = "N/A";
        List<Double> steps = new ArrayList<Double>();
        List<String> appNames = new ArrayList<String>();
        List<Double> appVals = new ArrayList<Double>();
        boolean inSteps = false;
        boolean inEpu = false;

        if (dumpsysBstat.length() > 0) {
            String[] lines = dumpsysBstat.split("\\n");
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i];
                if (tbm == 0.0 && line.contains("Time on battery:")) {
                    tbm = parseDurationMin(line.substring(line.indexOf("Time on battery:") + 16));
                } else if (som == 0.0 && line.contains("Screen on:")) {
                    som = parseDurationMin(line.substring(line.indexOf("Screen on:") + 10));
                } else if (line.contains("Amount discharged while screen on:")) {
                    pon = (int) parseNum(line.substring(line.lastIndexOf(':') + 1));
                } else if (line.contains("Amount discharged while screen off:")) {
                    poff = (int) parseNum(line.substring(line.lastIndexOf(':') + 1));
                } else if (line.contains("Amount discharged while screen doze:")) {
                    pdoz = (int) parseNum(line.substring(line.lastIndexOf(':') + 1));
                } else if (line.contains("Amount discharged (lower bound):")) {
                    pl = (int) parseNum(line.substring(line.lastIndexOf(':') + 1));
                } else if (line.contains("Amount discharged (upper bound):")) {
                    pu = (int) parseNum(line.substring(line.lastIndexOf(':') + 1));
                } else if (cap == 0.0 && line.contains("Capacity:")) {
                    capLine = line.substring(line.indexOf("Capacity:") + 9).trim();
                    cap = parseNum(capLine);
                }
                if (line.contains("Discharge step durations:")) {
                    inSteps = true;
                    continue;
                }
                if (inSteps) {
                    if (line.startsWith("    #") && steps.size() < 8) {
                        int plus = line.indexOf('+');
                        if (plus >= 0) {
                            double dm = parseDurationMin(line.substring(plus + 1));
                            if (dm > 0) steps.add(Double.valueOf(dm));
                        }
                    } else if (line.startsWith("  ") && !line.startsWith("    ")) {
                        inSteps = false;
                    }
                }
                if (line.contains("Estimated power use")) {
                    inEpu = true;
                    continue;
                }
                if (inEpu) {
                    if (line.startsWith("  ") && !line.startsWith("    ")) {
                        inEpu = false;
                    } else if (!line.contains("Capacity:") && line.contains(": ")) {
                        String ln = line.trim();
                        int ci = ln.indexOf(':');
                        if (ci > 0) {
                            String lb = ln.substring(0, ci).trim();
                            String rs = ln.substring(ci + 1).trim();
                            double val = parseNum(rs);
                            if (val > 0) {
                                String resolved = resolveUidLabel(lb);
                                appNames.add(resolved);
                                appVals.add(Double.valueOf(val));
                            }
                        }
                    }
                }
            }
        }

        double offMin = Math.max(0.0, tbm - som);
        double drainOnPctHr = som > 1.0 ? pon / (som / 60.0) : 0.0;
        double drainOffPctHr = offMin > 1.0 ? poff / (offMin / 60.0) : 0.0;
        double stepAvg = 0.0, stepMin = 0.0, stepMax = 0.0;
        if (steps.size() > 0) {
            stepMin = 1e9;
            double sum = 0.0;
            for (int i = 0; i < steps.size(); i++) {
                double d = steps.get(i).doubleValue();
                sum += d;
                if (d < stepMin) stepMin = d;
                if (d > stepMax) stepMax = d;
            }
            stepAvg = sum / steps.size();
        }

        List<Integer> order = new ArrayList<Integer>();
        for (int i = 0; i < appVals.size(); i++) order.add(Integer.valueOf(i));
        final List<Double> valsRef = appVals;
        Collections.sort(order, new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                return Double.compare(valsRef.get(b.intValue()).doubleValue(), valsRef.get(a.intValue()).doubleValue());
            }
        });
        JSONArray topApps = new JSONArray();
        double denom = cap > 0 ? cap : (order.size() > 0 ? appVals.get(order.get(0).intValue()).doubleValue() : 1.0);
        int lim = Math.min(6, order.size());
        for (int i = 0; i < lim; i++) {
            int idx = order.get(i).intValue();
            double mv = appVals.get(idx).doubleValue();
            JSONObject ao = new JSONObject();
            ao.put("name", appNames.get(idx));
            ao.put("mah", mv);
            ao.put("pct", denom > 0 ? (mv / denom) * 100.0 : 0.0);
            topApps.put(ao);
        }

        dr.put("capacityLine", capLine);
        dr.put("pctLow", pl);
        dr.put("pctHigh", pu);
        dr.put("pctOn", pon);
        dr.put("pctOff", poff);
        dr.put("pctDoze", pdoz);
        dr.put("onBattHrs", tbm / 60.0);
        dr.put("screenOnHrs", som / 60.0);
        dr.put("drainOnPctHr", drainOnPctHr);
        dr.put("drainOnMa", cap > 0 ? cap * drainOnPctHr / 100.0 : 0.0);
        dr.put("drainOffPctHr", drainOffPctHr);
        dr.put("drainOffMa", cap > 0 ? cap * drainOffPctHr / 100.0 : 0.0);
        dr.put("stepAvgMin", stepAvg);
        dr.put("stepMinMin", stepMin);
        dr.put("stepMaxMin", stepMax);
        dr.put("topApps", topApps);
        return dr;
    }

    private String resolveUidLabel(String lb) {
        Matcher m1 = Pattern.compile("(?i)^UID u([0-9]+)a([0-9]+)$").matcher(lb);
        if (m1.matches()) {
            int u = (int) parseNum(m1.group(1));
            int a = (int) parseNum(m1.group(2));
            String pkg = pkgMap.get(Integer.valueOf(u * 100000 + 10000 + a));
            if (pkg != null) return pkg;
        }
        Matcher m2 = Pattern.compile("(?i)^UID ([0-9]+)$").matcher(lb);
        if (m2.matches()) {
            int uid = (int) parseNum(m2.group(1));
            String pkg = pkgMap.get(Integer.valueOf(uid));
            if (pkg != null) return pkg;
        }
        return lb;
    }

    private String buildRawDump() {
        StringBuilder sb = new StringBuilder(4096);
        sb.append("[POWER_SUPPLY]\n");
        for (int i = 0; i < psLines.size(); i++) {
            sb.append(psLines.get(i)).append('\n');
        }
        sb.append("\n[UEVENT]\n");
        for (int i = 0; i < ueLines.size(); i++) {
            sb.append(ueLines.get(i)).append('\n');
        }
        if (accMap.size() > 0) {
            sb.append("\n[ACC_CONFIG_READONLY]\n");
            for (Map.Entry<String, String> e : accMap.entrySet()) {
                sb.append(e.getKey()).append('=').append(e.getValue()).append('\n');
            }
        }
        sb.append("\n[DUMPSYS_BATTERY]\n").append(dumpsysBattery).append('\n');
        return sb.toString();
    }

    private double clamp(double x) {
        return x < 0.0 ? 0.0 : (x > 100.0 ? 100.0 : x);
    }

    public static String getCsvHeader() {
        return "timestamp,status,soc_sys,pct_full,pct_design,soh_pct,deg_pct,voltage_v,ocv_v,current_ma_signed,power_w,temp_c,r_mohm,joule_w,usb_in_w,c_rate,energy_wh,ram_used_gb,gpu_mhz,score,grade";
    }

    public static String toCsvRow(JSONObject j) {
        JSONObject cap = j.optJSONObject("capacity");
        JSONObject hl = j.optJSONObject("healthDetail");
        JSONObject el = j.optJSONObject("electrical");
        JSONObject sp = j.optJSONObject("speed");
        JSONObject ls = j.optJSONObject("loss");
        JSONObject en = j.optJSONObject("energy");
        JSONObject hw = j.optJSONObject("hardware");
        JSONObject sc = j.optJSONObject("score");
        JSONObject gpu = hw != null ? hw.optJSONObject("gpu") : null;
        return String.format(Locale.US,
            "%d,%s,%.0f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.2f,%.4f,%.2f,%.2f,%.4f,%.4f,%.4f,%.4f,%.2f,%.0f,%.2f,%s",
            j.optLong("timestamp"),
            j.optString("status", ""),
            cap != null ? cap.optDouble("sys") : 0.0,
            cap != null ? cap.optDouble("pctFull") : 0.0,
            cap != null ? cap.optDouble("pctDesign") : 0.0,
            hl != null ? hl.optDouble("soh") : 0.0,
            hl != null ? hl.optDouble("degradation") : 0.0,
            el != null ? el.optDouble("v") : 0.0,
            el != null ? el.optDouble("vOcv") : 0.0,
            el != null ? el.optDouble("iMaSigned") : 0.0,
            el != null ? el.optDouble("pW") : 0.0,
            ls != null ? ls.optDouble("tempC") : 0.0,
            ls != null ? ls.optDouble("rMohmEff") : 0.0,
            ls != null ? ls.optDouble("pJouleW") : 0.0,
            ls != null ? ls.optDouble("usbW") : 0.0,
            sp != null ? sp.optDouble("cRate") : 0.0,
            en != null ? en.optDouble("eNowWh") : 0.0,
            hw != null ? hw.optDouble("ramUsedGb") : 0.0,
            gpu != null ? gpu.optDouble("curMhz") : 0.0,
            sc != null ? sc.optDouble("total") : 0.0,
            sc != null ? sc.optString("grade", "") : ""
        );
    }
}
