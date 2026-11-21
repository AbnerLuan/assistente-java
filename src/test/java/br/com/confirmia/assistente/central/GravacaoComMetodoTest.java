package br.com.confirmia.assistente.central;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agentes.BaseDaCentral;
import br.com.confirmia.assistente.central.CentralFalsa.Pedido;
import br.com.confirmia.assistente.central.CentralFalsa.Resp;

/**
 * Spec 11c, CA11c.5 (D4): o {@code GravacaoNaCentral.gravar(metodo, caminho, rotulo, corpo)} chamado direto (o {@code central._gravar} dos
 * testes do Python): POST, PUT, PATCH e DELETE; a assinatura da retentativa e {@code metodo + " " + caminho + json.dumps(corpo, sort_keys=True,
 * ensure_ascii=False, default=str)} (com corpo nulo termina em {@code null}); o mesmo corpo em metodos diferentes tem assinaturas distintas.
 * A CentralFalsa no loopback e o servidor; nenhuma rede real.
 */
@Timeout(120)
class GravacaoComMetodoTest extends BaseDaCentral {

	@Autowired
	ClienteDaCentral cliente;

	private GravacaoNaCentral gravacao(TurnoDaCentral turno) {
		return new GravacaoNaCentral(cliente, () -> turno);
	}

	private static Resp ok(Pedido p) {
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("descricao", "ok");
		corpo.put("chave", p.chave());
		return Resp.json(200, corpo);
	}

	// port: test_spec48_investimentos_central.py::test_ca48_9_mesmo_corpo_em_metodos_diferentes_tem_assinaturas_distintas
	@Test
	void ca11c_5_mesmo_corpo_em_metodos_diferentes_tem_assinaturas_distintas() {
		central.regra(p -> p.ordem() <= 2 ? Resp.silencio() : ok(p));
		var turno = TurnoDaCentral.novo("MAS48", relogio);
		var g = gravacao(turno);
		for (String metodo : List.of("PUT", "PATCH")) {
			assertThatThrownBy(() -> g.gravar(metodo, "/x", "/x", Map.of("a", 1))).isInstanceOf(ErroIncerto.class);
		}
		for (String metodo : List.of("PUT", "PATCH")) {
			g.gravar(metodo, "/x", "/x", Map.of("a", 1));
		}
		assertThat(central.chaves()).containsExactly("MAS48:1", "MAS48:2", "MAS48:1", "MAS48:2");
		assertThat(central.pedidos().stream().map(Pedido::metodo).toList()).containsExactly("PUT", "PATCH", "PUT", "PATCH");
	}

	@Test
	void ca11c_5_a_assinatura_pendente_leva_o_metodo_e_termina_em_null_sem_corpo() {
		central.regra(p -> Resp.silencio());
		var turno = TurnoDaCentral.novo("MSIG", relogio);
		var g = gravacao(turno);
		assertThatThrownBy(() -> g.gravar("DELETE", "/lancamentos/12", "/lancamentos/{id}", null)).isInstanceOf(ErroIncerto.class);
		assertThatThrownBy(() -> g.gravar("PATCH", "/lancamentos/12", "/lancamentos/{id}", Map.of("valor", "1"))).isInstanceOf(ErroIncerto.class);
		assertThatThrownBy(() -> g.gravar("POST", "/pendencias/7/concluir", "/pendencias/{id}/concluir", null)).isInstanceOf(ErroIncerto.class);
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("tipo", "DESPESA");
		corpo.put("categoria", "Moradia");
		assertThatThrownBy(() -> g.gravar("POST", "/lancamentos", "/lancamentos", corpo)).isInstanceOf(ErroIncerto.class);
		assertThat(turno.pendentes.keySet()).containsExactly("DELETE /lancamentos/12null", "PATCH /lancamentos/12{\"valor\": \"1\"}",
				"POST /pendencias/7/concluirnull", "POST /lancamentos{\"categoria\": \"Moradia\", \"tipo\": \"DESPESA\"}");
		assertThat(turno.pendentes.values()).containsExactly("MSIG:1", "MSIG:2", "MSIG:3", "MSIG:4");
	}

	@Test
	void ca11c_5_a_sobrecarga_antiga_sem_metodo_chama_post_e_o_delete_sai_sem_corpo() {
		central.regra(p -> ok(p));
		var turno = TurnoDaCentral.novo("MPOST", relogio);
		var g = gravacao(turno);
		g.gravar("/lancamentos", "/lancamentos", Map.of("tipo", "DESPESA"));
		g.gravar("DELETE", "/lancamentos/12", "/lancamentos/{id}", null);
		var pedidos = central.pedidos();
		assertThat(pedidos.get(0).metodo()).isEqualTo("POST");
		assertThat(pedidos.get(0).header("content-type")).isEqualTo("application/json");
		assertThat(pedidos.get(1).metodo()).isEqualTo("DELETE");
		assertThat(pedidos.get(1).corpo()).isEmpty();
		assertThat(pedidos.get(1).temHeader("content-type")).isFalse();
		assertThat(pedidos.get(1).temHeader("content-length")).isFalse();
		assertThat(pedidos.get(1).chave()).isEqualTo("MPOST:2");
	}

	@Test
	void ca11c_5_put_e_patch_com_corpo_saem_como_o_post_com_null_explicito() {
		central.regra(p -> ok(p));
		var g = gravacao(TurnoDaCentral.novo("MNUL", relogio));
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("obs", null);
		corpo.put("valor", "1");
		g.gravar("PATCH", "/lancamentos/12", "/lancamentos/{id}", corpo);
		g.gravar("PUT", "/saldos-manuais", "/saldos-manuais", Map.of("ativo", "CDB"));
		var p0 = central.pedidos().get(0);
		var p1 = central.pedidos().get(1);
		assertThat(p0.texto()).isEqualTo("{\"obs\":null,\"valor\":\"1\"}");
		assertThat(p0.header("content-type")).isEqualTo("application/json");
		assertThat(p1.metodo()).isEqualTo("PUT");
		assertThat(p1.header("content-type")).isEqualTo("application/json");
		assertThat(p1.temHeader("content-length")).isTrue();
	}
}
