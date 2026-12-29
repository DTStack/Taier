package com.dtstack.taier.elector.core.base.heartbeat.domain;

import java.io.Serializable;
import java.util.Objects;

/**
 * 心跳节点数据
 */
public class HeartBeatNode implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 心跳序列号
     */
    private Long seq;

    /**
     * 节点是否存活
     */
    private Boolean alive;

    /**
     * 额外数据
     */
    private String extraData;

    public HeartBeatNode() {
    }

    public HeartBeatNode(Long seq, Boolean alive) {
        this.seq = seq;
        this.alive = alive;
    }

    public static HeartBeatNode initHeartBeatNode() {
        return new HeartBeatNode(0L, true);
    }

    public static HeartBeatNode initNullHeartBeatNode() {
        return new HeartBeatNode(-1L, false);
    }

    /**
     *
     * @param source HeartBeatNode
     * @param target HeartBeatNode
     * @param isCover boolean
     */
    public static void copy(HeartBeatNode source, HeartBeatNode target, boolean isCover){
        if(isCover){
            target.setSeq(source.getSeq());
        }else{
            if(source.getSeq()!=null){
                target.setSeq(source.getSeq()+target.getSeq());
            }
        }
        if(source.getAlive() != null){
            target.setAlive(source.getAlive());
        }
    }

    // getters and setters
    public Long getSeq() {
        return seq;
    }

    public void setSeq(Long seq) {
        this.seq = seq;
    }

    public Boolean getAlive() {
        return alive;
    }

    public void setAlive(Boolean alive) {
        this.alive = alive;
    }

    public String getExtraData() {
        return extraData;
    }

    public void setExtraData(String extraData) {
        this.extraData = extraData;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        HeartBeatNode that = (HeartBeatNode) o;
        return Objects.equals(seq, that.seq) && Objects.equals(alive, that.alive) && Objects.equals(extraData, that.extraData);
    }

    @Override
    public int hashCode() {
        return Objects.hash(seq, alive, extraData);
    }
}
