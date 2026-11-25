package br.com.confirmia.assistente.logs;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.junit.jupiter.api.RepeatedTest;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.teste.TesteBase;
import br.com.confirmia.assistente.base.teste.Propaga;

/** CA01.5 sob concorrência: auto=1 simultâneos do mesmo usuário gravam uma única linha (no Python não há await entre o par). */
class ConcorrenciaDeAuditoriaTest extends TesteBase {

	private static final int PEDIDOS = 20;

	private List<MvcResult> largarJuntos(List<Supplier<MvcResult>> pedidos) throws Exception {
		var pool = Executors.newFixedThreadPool(pedidos.size());
		var pronto = new CountDownLatch(pedidos.size());
		var largada = new CountDownLatch(1);
		var futuros = new ArrayList<Future<MvcResult>>();
		try {
			for (var p : pedidos) {
				futuros.add(pool.submit(Propaga.call(() -> {
					pronto.countDown();
					largada.await();
					return p.get();
				})));
			}
			assertThat(pronto.await(10, TimeUnit.SECONDS)).isTrue();
			largada.countDown();
			var out = new ArrayList<MvcResult>();
			for (var f : futuros) {
				out.add(f.get(30, TimeUnit.SECONDS));
			}
			return out;
		}
		finally {
			pool.shutdownNow();
		}
	}

	private List<Supplier<MvcResult>> auto(String token, int n) {
		var l = new ArrayList<Supplier<MvcResult>>();
		for (int i = 0; i < n; i++) {
			l.add(() -> pegar(token, "auto", "1"));
		}
		return l;
	}

	@RepeatedTest(5)
	void ca01_5_auto_simultaneo_do_dono_grava_uma_unica_linha() throws Exception {
		var rs = largarJuntos(auto(tokenDoDono(), PEDIDOS));
		assertThat(rs).allSatisfy(r -> assertThat(status(r)).isEqualTo(200));
		assertThat(auditorias()).hasSize(1);
	}

	@RepeatedTest(5)
	void ca01_5_auto_simultaneo_de_um_usuario_grava_uma_unica_linha() throws Exception {
		long id = usuarioComLogs("simul");
		var rs = largarJuntos(auto(tokenDoUsuario(id), PEDIDOS));
		assertThat(rs).allSatisfy(r -> assertThat(status(r)).isEqualTo(200));
		assertThat(auditorias()).hasSize(1);
		assertThat(auditorias().getFirst()).containsEntry("usuario_id", id);
	}

	@RepeatedTest(5)
	void ca01_5_auto_simultaneo_de_usuarios_diferentes_nao_se_bloqueia() throws Exception {
		long a = usuarioComLogs("simula");
		long b = usuarioComLogs("simulb");
		var pedidos = new ArrayList<Supplier<MvcResult>>();
		pedidos.addAll(auto(tokenDoUsuario(a), 10));
		pedidos.addAll(auto(tokenDoUsuario(b), 10));
		pedidos.addAll(auto(tokenDoDono(), 10));
		var rs = largarJuntos(pedidos);
		assertThat(rs).allSatisfy(r -> assertThat(status(r)).isEqualTo(200));
		var porUsuario = auditorias().stream().map(l -> String.valueOf(l.get("usuario_id"))).toList();
		assertThat(porUsuario).containsExactlyInAnyOrder("null", String.valueOf(a), String.valueOf(b));
	}
}
