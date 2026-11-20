package com.phoenix.core.recovery;

import com.phoenix.core.failure.FailureEvent;

public interface RecoveryStrategy {

    RecoveryResult recover(FailureEvent failureEvent);

}