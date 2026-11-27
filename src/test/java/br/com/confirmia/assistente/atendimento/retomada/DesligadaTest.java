package br.com.confirmia.assistente.atendimento.retomada;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;

/**
 * CAV.1: com a chave {@code assistente.retomada.ativo} desligada (o padrão: esta classe não a liga), ou com a retomada desligada no número, o laço dá a
 * volta e nada sai, nenhuma linha nasce em {@code retomada_envio}, as rotas da VR dão 404 e a IA não ganha o campo {@code sem_interesse}.
 */
@Timeout(240)
class DesligadaTest extends BaseDaRetomada {

	private static final LocalDateTime DEPOIS_DE_7_DIAS = SEGUNDA_1830.plusDays(7).withHour(12).withMinute(0);

	@Test
	void cav1_1_chave_desligada_o_laco_com_conversas_paradas_ha_7_dias_nao_envia_nem_reserva_nada() {
		retomavel(CLI);
		retomavel(CLI2, numA, SEGUNDA_1830);
		relogio.definir(DEPOIS_DE_7_DIAS);
		assertThat(laco.voltar()).isZero();
		assertThat(ForaDoContexto.chamar(laco::voltarEmCadaCliente)).isZero();
		// várias voltas, com o tempo andando: nada
		assertThat(andar(DEPOIS_DE_7_DIAS, DEPOIS_DE_7_DIAS.plusMinutes(10), java.time.Duration.ofMinutes(1))).isEmpty();
		assertThat(envios()).isEmpty();
		assertThat(reservas()).isZero();
		assertThat(contar("atendimento_evento", "tipo LIKE 'retomada%'")).isZero();
		assertThat(contar("contato_sem_retomada", "")).isZero();
	}

	private long retomavel(String jid, long numero, LocalDateTime quando) {
		return retomavel(numero, jid, quando);
	}

	@Test
	void cav1_1_chave_desligada_a_subida_nao_mexe_nas_reservas_enviando() {
		long c = retomavel(CLI);
		jdbc.sql("INSERT INTO retomada_envio (conversa_id, inicio_da_sequencia, tentativa, estado, reservada_em) VALUES (?, ?, 1, 'enviando', ?)")
				.params(c, F.format(SEGUNDA_1830), F.format(SEGUNDA_1830.plusDays(1))).update();
		assertThat(laco.recuperarNaSubida()).isZero();
		assertThat(ForaDoContexto.chamar(laco::recuperarNaSubida)).isZero();
		assertThat(reservas("enviando")).as("com a chave desligada a subida nem lê a tabela").isEqualTo(1);
	}

	@Test
	void cav1_1_retomada_desligada_no_numero_nada_sai_mesmo_com_a_chave_ligada_no_resto() {
		// a chave está desligada nesta classe; o número também: dois fechos ao mesmo tempo, e o número desligado vale sozinho na classe da chave ligada
		jdbc.sql("UPDATE retomada_config SET ligada = false WHERE numero_id = ?").param(numA).update();
		retomavel(CLI);
		relogio.definir(DEPOIS_DE_7_DIAS);
		assertThat(laco.voltar()).isZero();
		assertThat(envios()).isEmpty();
		assertThat(reservas()).isZero();
	}

	@Test
	void cav1_1_chave_desligada_as_rotas_da_retomada_respondem_404_e_o_put_nao_grava() {
		String url = ROTA.formatted(numA);
		var leitura = get(url, tokenDoDono());
		assertThat(status(leitura)).isEqualTo(404);
		assertThat(json(leitura).path("detail").asString()).isEqualTo("Not Found");
		jdbc.sql("DELETE FROM retomada_config").update();
		var escrita = put(url, tokenDoDono(), "{\"ligada\":true,\"tentativas\":[{\"apos_dias\":1,\"texto\":\"oi\"}]}");
		assertThat(status(escrita)).isEqualTo(404);
		assertThat(contar("retomada_config", "")).as("o PUT com a chave desligada não grava").isZero();
		// o 404 vale também sem token e com número que não existe? sem token continua 401 (a autenticação vem antes de a rota existir)
		assertThat(status(get(url, null))).isEqualTo(401);
	}

	@Test
	void cav1_1_chave_desligada_palavra_de_saida_nao_marca_ninguem_e_nao_grava_evento() {
		long c = retomavel(CLI);
		clienteEmPalavras("PARE!");
		assertThat(contar("contato_sem_retomada", "")).isZero();
		assertThat(contar("atendimento_evento", "conversa_id = ? AND tipo LIKE 'retomada%'", c)).isZero();
	}

	private void clienteEmPalavras(String texto) {
		cliente(texto);
		assentar();
	}

	@Test
	void cav1_1_chave_desligada_a_ia_que_devolve_sem_interesse_e_ignorada() {
		config(numA, "modo", "sombra");
		PonteDasFalsas.nuvemRoteiro(Nuvem.decidir(Map.of("acao", "nao_responder", "motivo", "m", "sem_interesse", true)));
		cicloCom("não quero nada, obrigado");
		assertThat(contar("contato_sem_retomada", "")).isZero();
		assertThat(contar("atendimento_evento", "tipo LIKE 'retomada%'")).isZero();
		List<Map<String, Object>> pedidos = pedidos();
		assertThat(pedidos).hasSize(1);
		assertThat(pedidos.getFirst().get("erro")).as("o campo desconhecido não vira erro do pedido").isNull();
	}
}
