package com.paisamitra.mockbiller.chaos;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** GET/PUT /chaos: the ops "Chaos panel" (Phase 7) drives demos through this. */
@RestController
public class ChaosController {

    private final ChaosConfig chaos;

    public ChaosController(ChaosConfig chaos) {
        this.chaos = chaos;
    }

    @GetMapping("/chaos")
    public ChaosConfig.Chaos get() {
        return chaos.get();
    }

    @PutMapping("/chaos")
    public ChaosConfig.Chaos set(@RequestBody ChaosConfig.Chaos newChaos) {
        chaos.set(newChaos);
        return newChaos;
    }
}
