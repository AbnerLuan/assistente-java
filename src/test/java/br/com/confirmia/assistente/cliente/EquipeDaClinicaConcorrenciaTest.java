package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/**
 * CAP.21 e CAP.22 sob concorrência (spec P, P4, D16): os pedidos da equipe do mesmo cliente se serializam. Duas threads convidando com uma vaga só: uma passa e a outra recebe 409; dois
 * responsáveis se desativando ao mesmo tempo: sobra um ativo e o outro pedido é recusado.
 */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class EquipeDaClinicaConcorrenciaTest extends BaseDoPainelDoCliente {

	private static final String ROTA = "/api/cliente/usuarios";

	private String responsavelDeB;

	private static LinkedHashMap<String, String> grade() {
		var grade = new LinkedHashMap<>(funcoesDoCliente());
		grade.put("cliente_config", "editar");
		grade.put("cliente_equipe", "editar");
		return grade;
	}

	@BeforeEach
	void semear() {
		responsavelDeB = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", grade());
	}

	/** Roda as chamadas juntas (largada na mesma trava) e devolve os status na ordem. */
	private static List<Integer> juntas(List<Callable<Integer>> chamadas) throws Exception {
		var pool = Executors.newFixedThreadPool(chamadas.size());
		var largada = new CountDownLatch(1);
		try {
			var futuros = new ArrayList<Future<Integer>>();
			for (var chamada : chamadas) {
				futuros.add(pool.submit(() -> {
					largada.await();
					return chamada.call();
				}));
			}
			largada.countDown();
			var status = new ArrayList<Integer>();
			for (var f : futuros) {
				status.add(f.get());
			}
			return status;
		}
		finally {
			pool.shutdownNow();
		}
	}

	@Test
	void cap21_dois_convites_com_uma_vaga_so_um_passa_e_o_outro_recebe_409() throws Exception {
		// o limite padrão é 3: o responsável e mais um já ocupam duas vagas
		assertThat(status(pedirFora("POST", ROTA, responsavelDeB, "{\"nome\":\"Rita\",\"email\":\"rita@clinica-b.example.com\",\"perfil\":\"recepcao\"}")))
				.isEqualTo(201);
		for (int rodada = 0; rodada < 1; rodada++) {
			var status = juntas(List.of(
					() -> status(pedirFora("POST", ROTA, responsavelDeB, "{\"nome\":\"Ana\",\"email\":\"ana@clinica-b.example.com\",\"perfil\":\"recepcao\"}")),
					() -> status(pedirFora("POST", ROTA, responsavelDeB, "{\"nome\":\"Gil\",\"email\":\"gil@clinica-b.example.com\",\"perfil\":\"gestao\"}"))));
			assertThat(status).containsExactlyInAnyOrder(201, 409);
		}
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_usuario WHERE tenant_id = 2 AND ativo")).isEqualTo("3");
	}

	@Test
	void cap22_dois_responsaveis_se_desativando_ao_mesmo_tempo_sobra_um_ativo() throws Exception {
		String segundo = usuarioDoCliente(2, 291, "bia2.b", grade());
		var status = juntas(List.of(() -> status(pedirFora("PUT", ROTA + "/291", responsavelDeB, "{\"ativo\":false}")),
				() -> status(pedirFora("PUT", ROTA + "/" + USUARIO_DE_B, segundo, "{\"ativo\":false}"))));
		assertThat(status).filteredOn(s -> s == 200).hasSize(1);
		assertThat(status).filteredOn(s -> s != 200).hasSize(1).allMatch(s -> s == 409 || s == 403 || s == 401);
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_usuario u WHERE u.tenant_id = 2 AND u.ativo AND EXISTS (SELECT 1 FROM painel_permissao p "
				+ "WHERE p.usuario_id = u.id AND p.funcao = 'cliente_equipe' AND p.nivel = 'editar')")).isEqualTo("1");
	}

	@Test
	void cap22_dois_responsaveis_se_rebaixando_ao_mesmo_tempo_sobra_um_responsavel() throws Exception {
		String segundo = usuarioDoCliente(2, 291, "bia2.b", grade());
		var status = juntas(List.of(() -> status(pedirFora("PUT", ROTA + "/291", responsavelDeB, "{\"perfil\":\"gestao\"}")),
				() -> status(pedirFora("PUT", ROTA + "/" + USUARIO_DE_B, segundo, "{\"perfil\":\"gestao\"}"))));
		assertThat(status).filteredOn(s -> s == 200).hasSize(1);
		assertThat(status).filteredOn(s -> s != 200).hasSize(1).allMatch(s -> s == 409 || s == 403);
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_permissao WHERE tenant_id = 2 AND funcao = 'cliente_equipe' AND nivel = 'editar'"))
				.isEqualTo("1");
	}
}
