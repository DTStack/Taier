package com.dtstack.taier.elector.common.client.leaderlatch;

/**
 * LeaderLatch监听器接口，主从选举接口实现
 *
 * @author changlu
 * @date 2025/12/7
 */
public interface ILeaderLatchListener {

    public void isLeader();

    public void notLeader();

}
