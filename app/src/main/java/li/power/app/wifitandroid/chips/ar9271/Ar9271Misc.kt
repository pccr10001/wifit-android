package li.power.app.wifitandroid.chips.ar9271

import li.power.app.wifitandroid.chips.Ar9271Reg as R

object Ar9271Key {
    fun keyreset(hw: AthHw, entry: Int, micCombined: Boolean = false) {
        val base = arKeytable(entry)
        val keyType = hw.read(base + 20)
        hw.enableWriteBuffer()
        for (off in intArrayOf(0, 4, 8, 12, 16)) hw.write(base + off, 0)
        hw.write(base + 20, R.AR_KEYTABLE_TYPE_CLR)
        hw.write(base + 24, 0)
        hw.write(base + 28, 0)
        if (keyType == R.AR_KEYTABLE_TYPE_TKIP) {
            val mic = arKeytable(entry + 64)
            for (off in intArrayOf(0, 4, 8, 12)) hw.write(mic + off, 0)
            if (micCombined) { hw.write(mic + 16, 0); hw.write(mic + 20, R.AR_KEYTABLE_TYPE_CLR) }
        }
        hw.writeFlush()
    }

    fun initCrypto(hw: AthHw) { for (i in 0 until R.AR_KEYTABLE_SIZE) keyreset(hw, i) }
}

object Ar9271MacQueue {
    private fun ensureTxq(hw: AthHw) {
        if (hw.txq.isEmpty()) repeat(R.ATH9K_NUM_TX_QUEUES) { hw.txq.add(Ar9271TxQueueInfo()) }
    }

    fun setTxqProps(hw: AthHw, q: Int, qinfo: Ar9271TxQueueInfo) {
        val qi = hw.txq[q]
        qi.tqiSubtype = qinfo.tqiSubtype
        qi.tqiQflags = qinfo.tqiQflags
        qi.tqiAifs = if (qinfo.tqiAifs == R.TXQ_USEDEFAULT) R.INIT_AIFS else minOf(qinfo.tqiAifs, 255)
        if (qinfo.tqiCwmin != R.TXQ_USEDEFAULT) {
            val cw = minOf(qinfo.tqiCwmin, 1024); var v = 1
            while (v < cw) v = (v shl 1) or 1
            qi.tqiCwmin = v
        } else qi.tqiCwmin = qinfo.tqiCwmin
        if (qinfo.tqiCwmax != R.TXQ_USEDEFAULT) {
            val cw = minOf(qinfo.tqiCwmax, 1024); var v = 1
            while (v < cw) v = (v shl 1) or 1
            qi.tqiCwmax = v
        } else qi.tqiCwmax = R.INIT_CWMAX
        qi.tqiShretry = if (qinfo.tqiShretry != 0) minOf(qinfo.tqiShretry, 15) else R.INIT_SH_RETRY
        qi.tqiLgretry = if (qinfo.tqiLgretry != 0) minOf(qinfo.tqiLgretry, 15) else R.INIT_LG_RETRY
        qi.tqiCbrPeriod = qinfo.tqiCbrPeriod
        qi.tqiCbrOverflowLimit = qinfo.tqiCbrOverflowLimit
        qi.tqiBurstTime = qinfo.tqiBurstTime
        qi.tqiReadyTime = qinfo.tqiReadyTime
    }

    fun setupTxqueue(hw: AthHw, qtype: Int, qinfo: Ar9271TxQueueInfo): Int {
        ensureTxq(hw)
        val q = when (qtype) {
            R.TXQ_BEACON -> R.ATH9K_NUM_TX_QUEUES - 1
            R.TXQ_CAB -> R.ATH9K_NUM_TX_QUEUES - 2
            R.TXQ_DATA -> qinfo.tqiSubtype
            else -> throw NotImplementedError("TX queue type $qtype not ported")
        }
        hw.txq[q] = Ar9271TxQueueInfo(tqiType = qtype, tqiPhysCompBuf = qinfo.tqiPhysCompBuf)
        setTxqProps(hw, q, qinfo)
        return q
    }

    private fun clearQueueInterrupts(hw: AthHw, q: Int) {
        val bit = (1 shl q).inv()
        hw.txokInterruptMask = hw.txokInterruptMask and bit
        hw.txerrInterruptMask = hw.txerrInterruptMask and bit
        hw.txdescInterruptMask = hw.txdescInterruptMask and bit
        hw.txeolInterruptMask = hw.txeolInterruptMask and bit
        hw.txurnInterruptMask = hw.txurnInterruptMask and bit
    }

    private fun setTxqInterrupts(hw: AthHw) {
        hw.enableWriteBuffer()
        hw.write(R.AR_IMR_S0, sm(hw.txokInterruptMask, R.AR_IMR_S0_QCU_TXOK) or sm(hw.txdescInterruptMask, R.AR_IMR_S0_QCU_TXDESC))
        hw.write(R.AR_IMR_S1, sm(hw.txerrInterruptMask, R.AR_IMR_S1_QCU_TXERR) or sm(hw.txeolInterruptMask, R.AR_IMR_S1_QCU_TXEOL))
        hw.imrs2Reg = hw.imrs2Reg and R.AR_IMR_S2_QCU_TXURN.inv()
        hw.imrs2Reg = hw.imrs2Reg or (hw.txurnInterruptMask and R.AR_IMR_S2_QCU_TXURN)
        hw.write(R.AR_IMR_S2, hw.imrs2Reg)
        hw.writeFlush()
    }

    fun resetTxqueue(hw: AthHw, q: Int) {
        val qi = hw.txq[q]
        if (qi.tqiType == R.TXQ_INACTIVE) return
        var cwmin: Int
        if (qi.tqiCwmin == R.TXQ_USEDEFAULT) { cwmin = 1; while (cwmin < R.INIT_CWMIN) cwmin = (cwmin shl 1) or 1 }
        else cwmin = qi.tqiCwmin
        hw.enableWriteBuffer()
        hw.write(arDlclIfs(q), sm(cwmin, R.AR_D_LCL_IFS_CWMIN) or sm(qi.tqiCwmax, R.AR_D_LCL_IFS_CWMAX) or sm(qi.tqiAifs, R.AR_D_LCL_IFS_AIFS))
        hw.write(arDretryLimit(q), sm(R.INIT_SSH_RETRY, R.AR_D_RETRY_LIMIT_STA_SH) or sm(R.INIT_SLG_RETRY, R.AR_D_RETRY_LIMIT_STA_LG) or sm(qi.tqiShretry, R.AR_D_RETRY_LIMIT_FR_SH))
        hw.write(arQmisc(q), R.AR_Q_MISC_DCU_EARLY_TERM_REQ)
        hw.write(arDmisc(q), R.AR_D_MISC_CW_BKOFF_EN or R.AR_D_MISC_FRAG_WAIT_EN or 0x2)
        if (qi.tqiReadyTime != 0 && qi.tqiType != R.TXQ_CAB) {
            hw.write(arQrdytimecfg(q), sm(qi.tqiReadyTime, R.AR_Q_RDYTIMECFG_DURATION) or R.AR_Q_RDYTIMECFG_EN)
        }
        hw.write(arDchntime(q), sm(qi.tqiBurstTime, R.AR_D_CHNTIME_DUR) or (if (qi.tqiBurstTime != 0) R.AR_D_CHNTIME_EN else 0))
        hw.writeFlush()
        if (qi.tqiType == R.TXQ_BEACON) {
            hw.rmw(arQmisc(q), R.AR_Q_MISC_FSP_DBA_GATED or R.AR_Q_MISC_BEACON_USE or R.AR_Q_MISC_CBR_INCR_DIS1, 0)
            hw.rmw(arDmisc(q), (R.AR_D_MISC_ARB_LOCKOUT_CNTRL_GLOBAL shl R.AR_D_MISC_ARB_LOCKOUT_CNTRL_S) or
                R.AR_D_MISC_BEACON_USE or R.AR_D_MISC_POST_FR_BKOFF_DIS, 0)
        } else if (qi.tqiType == R.TXQ_CAB) {
            hw.rmw(arQmisc(q), R.AR_Q_MISC_FSP_DBA_GATED or R.AR_Q_MISC_CBR_INCR_DIS1 or R.AR_Q_MISC_CBR_INCR_DIS0, 0)
            val value = (qi.tqiReadyTime - (hw.swBeaconResponseTime - hw.dmaBeaconResponseTime)) * 1024
            hw.enableWriteBuffer()
            hw.write(arQrdytimecfg(q), value or R.AR_Q_RDYTIMECFG_EN)
            hw.rmw(arDmisc(q), R.AR_D_MISC_ARB_LOCKOUT_CNTRL_GLOBAL shl R.AR_D_MISC_ARB_LOCKOUT_CNTRL_S, 0)
            hw.writeFlush()
        }
        clearQueueInterrupts(hw, q)
        if ((qi.tqiQflags and R.TXQ_FLAG_TXINT_ENABLE) != 0) {
            hw.txokInterruptMask = hw.txokInterruptMask or (1 shl q)
            hw.txerrInterruptMask = hw.txerrInterruptMask or (1 shl q)
        }
        if ((qi.tqiQflags and R.TXQ_FLAG_TXDESCINT_ENABLE) != 0) hw.txdescInterruptMask = hw.txdescInterruptMask or (1 shl q)
        if ((qi.tqiQflags and R.TXQ_FLAG_TXEOLINT_ENABLE) != 0) hw.txeolInterruptMask = hw.txeolInterruptMask or (1 shl q)
        if ((qi.tqiQflags and R.TXQ_FLAG_TXURNINT_ENABLE) != 0) hw.txurnInterruptMask = hw.txurnInterruptMask or (1 shl q)
        setTxqInterrupts(hw)
    }

    private fun htcDataQinfo(subtype: Int) = Ar9271TxQueueInfo(
        tqiSubtype = subtype, tqiAifs = R.TXQ_USEDEFAULT, tqiCwmin = R.TXQ_USEDEFAULT,
        tqiCwmax = R.TXQ_USEDEFAULT, tqiQflags = R.TXQ_FLAG_TXEOLINT_ENABLE or R.TXQ_FLAG_TXDESCINT_ENABLE)

    fun initTxQueues(hw: AthHw) {
        ensureTxq(hw)
        setupTxqueue(hw, R.TXQ_BEACON, Ar9271TxQueueInfo(tqiAifs = 1, tqiCwmin = 0, tqiCwmax = 0))
        setupTxqueue(hw, R.TXQ_CAB, htcDataQinfo(0))
        for (subtype in intArrayOf(1, 0, 2, 3)) setupTxqueue(hw, R.TXQ_DATA, htcDataQinfo(subtype))
    }

    fun initQueues(hw: AthHw) {
        hw.enableWriteBuffer()
        for (i in 0 until R.AR_NUM_DCU) hw.write(arDqcumask(i), 1 shl i)
        hw.writeFlush()
        hw.intrTxqs = 0
        for (i in 0 until R.ATH9K_NUM_TX_QUEUES) resetTxqueue(hw, i)
    }
}

object Ar9271Gpio {
    private fun cfgOutputMux(hw: AthHw, gpio: Int, muxType: Int) {
        val addr = if (gpio > 11) R.AR_GPIO_OUTPUT_MUX3 else throw NotImplementedError("only led pin MUX3 ported")
        val shift = (gpio % 6) * 5
        hw.rmw(addr, muxType shl shift, 0x1f shl shift)
    }

    fun gpioRequestOut(hw: AthHw, gpio: Int, signalType: Int) {
        val shift = gpio shl 1
        hw.rmw(R.AR_GPIO_OE_OUT, R.AR_GPIO_OE_OUT_DRV_ALL shl shift, R.AR_GPIO_OE_OUT_DRV shl shift)
        cfgOutputMux(hw, gpio, signalType)
    }

    fun setGpio(hw: AthHw, gpio: Int, valIn: Int) {
        val v = if (valIn != 0) 0 else 1
        hw.rmw(R.AR_GPIO_IN_OUT, v shl gpio, 1 shl gpio)
    }

    fun ledInit(hw: AthHw) {
        gpioRequestOut(hw, R.ATH_LED_PIN_9271, R.AR_GPIO_OUTPUT_MUX_AS_OUTPUT)
        setGpio(hw, R.ATH_LED_PIN_9271, 1)
    }
}
