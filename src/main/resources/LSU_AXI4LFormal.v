`default_nettype none

module LSU_AXI4LFormal #(
    parameter ADDR_WIDTH=32,
    parameter DATA_WIDTH=32
) (
    /* Core Interface */
    input  wire                    req,
    input  wire                    gnt,
    input  wire                    ren,
    input  wire                    wen,
    input  wire [             1:0] op_width,
    input  wire                    op_unsigned,
    input  wire [  ADDR_WIDTH-1:0] addr,
    input  wire [  DATA_WIDTH-1:0] wdata,
    input  wire [DATA_WIDTH/8-1:0] wmask,
    input  wire                    rdata_ready,
    input  wire                    rdata_valid,
    input  wire [  DATA_WIDTH-1:0] rdata_bits,
    input  wire                    fault,
    input  wire                    rd_misalig,
    input  wire                    wr_misalig,

    // last request
    input  wire                    last_ren,
    input  wire                    last_wen,
    input  wire [             1:0] last_op_width,
    input  wire                    last_op_unsigned,
    input  wire [  ADDR_WIDTH-1:0] last_addr,
    input  wire [  DATA_WIDTH-1:0] last_wdata,
    input  wire [DATA_WIDTH/8-1:0] last_wmask,

    /* AXI4-Lite Interface */
    // Clock and Reset
    input  wire                    ACLK,
    input  wire                    ARESETn,
    // Read Address Channel
    input  wire                    ARREADY,
    input  wire                    ARVALID,
    input  wire [  ADDR_WIDTH-1:0] ARADDR,
    input  wire [             2:0] ARPROT,
    // Read Data Channel
    input  wire                    RREADY,
    input  wire                    RVALID,
    input  wire [  DATA_WIDTH-1:0] RDATA,
    input  wire [             1:0] RRESP,
    // Write Address Channel
    input  wire                    AWREADY,
    input  wire                    AWVALID,
    input  wire [  ADDR_WIDTH-1:0] AWADDR,
    input  wire [             2:0] AWPROT,
    // Write Data Channel
    input  wire                    WREADY,
    input  wire                    WVALID,
    input  wire [  DATA_WIDTH-1:0] WDATA,
    input  wire [DATA_WIDTH/8-1:0] WSTRB,
    // Write Response Channel
    input  wire                    BREADY,
    input  wire                    BVALID,
    input  wire [             1:0] BRESP
);

    /* Core Formal Assertions */
    reg f_past_valid = 1'b0;
    always @(posedge ACLK)
	    f_past_valid <= 1'b1;

    // assert reset on first cycle
    always @*
        if (!f_past_valid)
            assume(!ARESETn);
        else
            assume(ARESETn);
    
    reg not_in_reset = 1'b0;
    always @(posedge ACLK)
        not_in_reset <= $past(f_past_valid) && f_past_valid
                        && $past(ARESETn, 2) && $past(ARESETn) && ARESETn;

    reg misaligned = 1'b0;
    // always @(*) begin
    //     misaligned <= 1'b0;
    //     if (op_width == 2'd1) begin // op_width == HWORD
    //         if (addr[0] != 1'd0)
    //             misaligned <= 1'b1;
    //     end
    //     else if ((op_width == 2'd2) || (op_width == 2'd3)) begin // op_width == WORD or DWORD
    //         if (addr[1:0] != 2'd0)
    //             misaligned <= 1'b1;
    //     end
    // end

    
    wire read_req = req && gnt && ren;
    wire not_read_req = !(req || gnt || ren);
    wire write_req = req && gnt && wen;
    wire not_write_req = !(req || gnt || wen);

    // There can be only one request at a time
    always @(*)
        assume(ren + wen < 2);

    // read / write lines are only asserted together with req
    always @(*)
        if (ren)
            assume(req);
    always @(*)
        if (wen)
            assume(req);

    // request lines should only go down after grant
    always @(posedge ACLK) begin
        if ($past(req) && $past(ren) && $past(!gnt))
            assume(ren);
        if ($past(req) && $past(wen) && $past(!gnt))
            assume(wen);
    end

    // request stays stable until grant
    always @(posedge ACLK)
        if ($past(req) && !$past(gnt)) begin
            assume($stable(ren));
            assume($stable(wen));
            assume($stable(op_width));
            assume($stable(op_unsigned));
            assume($stable(addr));
            assume($stable(wdata));
        end

    // only assert *VALID lines on request
    always @(*)
        if (!req) begin
            assert(!ARVALID);
            assert(!AWVALID);
            assert(!WVALID);
        end

    // inactive channel *VALID lines shold stay deasserted
    // active *VALID lines should be asserted
    always @(posedge ACLK) begin
        if (not_in_reset && req && ren && gnt && !misaligned) begin
            assert(ARVALID);
            assert(!AWVALID);
            assert(!WVALID);
        end
        if (not_in_reset && req && wen && gnt && !misaligned) begin
            assert(!ARVALID);
            assert(AWVALID);
            assert(WVALID);
        end
    end

    /* cover properties */
    // single read request, subordinate is always ready
    always @(posedge ACLK)
        if (not_in_reset) begin
            assume(ARESETn);
            assume(ARREADY);
            cover($past(not_read_req, 2) && $past(read_req) && $past(addr == 32'h12345678) && !$past(rdata_valid)
                && $past(ARADDR == 32'h12345678) && $past(ARVALID)
                && !read_req && rdata_valid);
        end
    
    // single slow read request blocked by subordinate
    always @(posedge ACLK)
        if (not_in_reset) begin
            assume(ARESETn);
            assume(!wen);
            cover($past(req && !gnt && ren, 2)
                  && $past(ARVALID && ARADDR == 32'h12345678, 2)
                  && $past(read_req) && !$past(rdata_valid)
                  //&& $past(ARADDR == 32'h12345678) && $past(ARVALID)
                  && !read_req && rdata_valid);
        end
    
    // single slow read response followed by fast read
    always @(posedge ACLK)
        if (not_in_reset) begin
            assume(ARESETn);
            assume(!wen);
            cover($past(req && ren && gnt, 3) //&& !$past(rdata_valid, 3)
                  && $past(ARADDR == 32'h12345678, 3) && $past(ARVALID, 3)
                  && $past(!req && !rdata_valid, 2)
                  && $past(read_req && rdata_valid && rdata_bits == 32'h100)
                  && rdata_valid);
        end
    
    // pipelined reads
    always @(posedge ACLK)
        if (not_in_reset) begin
            assume(ARESETn);
            cover($past(read_req, 2) && $past(read_req) &&
                  $past(rdata_valid && rdata_valid));
        end

    /* Use right byte lanes */
    // load byte
    // always @(*)
    //     if (RVALID && last_op_width == 2'b00) begin
    //         assume(ARESETn);
    //         if (last_addr[1:0] == 2'b00) assert(RDATA[7:0] == rdata_bits[7:0]);
    //         if (last_addr[1:0] == 2'b01) assert(RDATA[15:8] == rdata_bits[7:0]);
    //         if (last_addr[1:0] == 2'b10) assert(RDATA[23:16] == rdata_bits[7:0]);
    //         if (last_addr[1:0] == 2'b11) assert(RDATA[31:24] == rdata_bits[7:0]);
    //     end
    // // load half word
    // always @(*)
    //     if (RVALID && last_op_width == 2'b01) begin
    //         assume(ARESETn);
    //         if (last_addr[1:0] == 2'b00) assert(RDATA[15:0] == rdata_bits[15:0]);
    //         if (last_addr[1:0] == 2'b10) assert(RDATA[31:16] == rdata_bits[15:0]);
    //     end
    // load word
    always @(*)
        if (RVALID) begin
            assume(ARESETn);
            if (last_addr[1:0] == 2'b00) begin 
                assert(RDATA[31:0] == rdata_bits[31:0]);
                assert(rdata_valid);
            end
        end
    // // store byte
    // always @(*)
    //     if (AWVALID && WVALID && op_width == 2'b00) begin
    //         assume(ARESETn);
    //         if (addr[1:0] == 2'b00) assert(WDATA[7:0] == wdata[7:0] && WSTRB == 4'b0001);
    //         if (addr[1:0] == 2'b01) assert(WDATA[15:8] == wdata[7:0] && WSTRB == 4'b0010);
    //         if (addr[1:0] == 2'b10) assert(WDATA[23:16] == wdata[7:0] && WSTRB == 4'b0100);
    //         if (addr[1:0] == 2'b11) assert(WDATA[31:24] == wdata[7:0] && WSTRB == 4'b1000);
    //         assert(AWADDR[1:0] == 2'b00);
    //     end
    // // store hword
    // always @(*)
    // if (AWVALID && WVALID && op_width == 2'b01) begin
    //     assume(ARESETn);
    //     if (addr[1:0] == 2'b00) assert(WDATA[15:0] == wdata[15:0] && WSTRB == 4'b0011);
    //     if (addr[1:0] == 2'b10) assert(WDATA[31:16] == wdata[15:0] && WSTRB == 4'b1100);
    //     assert(AWADDR[1:0] == 2'b00);
    // end

    // store word
    always @(*)
        if (AWVALID && WVALID) begin
            assume(ARESETn);
            assert(WDATA[31:0] == wdata[31:0] && WSTRB == wmask);
            assert(AWADDR[1:0] == 2'b00);
        end
    
    /* Sign extension and zero extension */
    // Byte Loads
    // wire byte_sign_extended = &rdata_bits[DATA_WIDTH-1:8];
    // wire byte_zero_extended = !(|rdata_bits[DATA_WIDTH-1:8]);
    // always @(posedge ACLK)
    //     if (f_past_valid && $past(read_req) && (RVALID && RREADY) && last_op_width == 2'b00) begin
    //         assume(ARESETn);
    //         if (!last_op_unsigned && rdata_bits[7])
    //             assert(byte_sign_extended);
    //         else 
    //             assert(byte_zero_extended);
    //     end

    // // Halfword Loads
    // wire hword_sign_extended = &rdata_bits[DATA_WIDTH-1:16];
    // wire hword_zero_extended = !(|rdata_bits[DATA_WIDTH-1:16]);
    // always @(posedge ACLK)
    //     if (f_past_valid && $past(read_req) && (RVALID && RREADY) && last_op_width == 2'b01) begin
    //         assume(ARESETn);
    //         if (!last_op_unsigned && rdata_bits[15])
    //             assert(hword_sign_extended);
    //         else 
    //             assert(hword_zero_extended);
    //     end

    // // Ensure that misaligned flag is raised and not raised
    // always @(posedge ACLK) begin
    //     if (misaligned && ren)
    //         assert(rd_misalig); 
    //     else
    //         assert(!rd_misalig); 
    //     if (misaligned && wen)
    //         assert(wr_misalig);
    //     else
    //         assert(!wr_misalig);
    // end
    

    /* AXI4-Lite Formal Assertions */

    // During reset a manager interface must drive ARVALID, AWVALID, and WVALID low. (A3-40)
    // FIXME: it seems like chisel doesn't yet support active low async resets
    // always @(*)
    //     if (!ARESETn) begin
    //         assert(!ARVALID);
    //         assert(!AWVALID);
    //         assert(!WVALID);
    //     end

    // The earliest point after reset that a Manager is permitted to begin driving ARVALID, AWVALID,
    // or WVALID high is at a rising ACLK edge after ARESETn is high (example figure). (A3-40)
    always @(posedge ACLK)
        // assert that valid doesn't go high at the edge ARESETn is deasserted
        if (f_past_valid && ARESETn && $past(!ARESETn)) begin
            assert(!ARVALID);
            assert(!AWVALID);
            assert(!WVALID);
        end
    
    // When asserted, AWVALID must remain asserted until the rising clock edge after the Subordinate
    // asserts AWREADY. (A3-42)
    always @(posedge ACLK)
        if (f_past_valid && $past(ARESETn) && $past(AWVALID) && !AWVALID)
            assert($past(AWREADY));
    
    // When asserted, WVALID must remain asserted until the rising clock edge after the Subordinate
    // asserts WREADY. (A3-43)
    always @(posedge ACLK)
    if (f_past_valid && $past(ARESETn) && $past(WVALID) && !WVALID)
        assert($past(WREADY));

    // When asserted, ARVALID must remain asserted until the rising clock edge after the Subordinate
    // asserts the ARREADY signal. (A3-43)
    always @(posedge ACLK)
    if (f_past_valid && $past(ARESETn) && $past(ARVALID) && !ARVALID)
        assert($past(ARREADY));

endmodule
