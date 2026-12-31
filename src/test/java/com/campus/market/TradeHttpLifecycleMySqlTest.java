package com.campus.market;

import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/** Standard HTTP acceptance: two application restarts, database remains running. */
@EnabledIfSystemProperty(named="b.http.mysql",matches="true")
class TradeHttpLifecycleMySqlTest extends TradeHttpAcceptance {}
