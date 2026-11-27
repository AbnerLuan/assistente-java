package br.com.confirmia.assistente.atendimento.relatorios;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;

import tools.jackson.databind.JsonNode;

/**
 * CAR.20 a CAR.23 (spec R, R4): o relatório mensal emitido às 07:00 do dia 1 para o mês fechado, o recorte do teste, os mesmos números da prévia, sem a conta em reais, sem
 * as sentinelas, só para cliente ativo com início do teste, o título da lista e o 403 da Recepção.
 */
class RelatorioMensalTest extends BaseDosRelatorios {

	@Autowired
	private MarcosDoRelatorio marcos;

	private PercursoDosClientes.Resultado volta() {
		return ForaDoContexto.chamar(marcos::volta);
	}

	@BeforeEach
	void cenario() {
		numeroDoCliente(2, 201, "atend-b1");
	}

	@Test
	void car20_o_mensal_de_dezembro_sai_as_07_00_do_dia_1_e_nao_duplica() {
		aprovadoEm(2, "2026-10-15 10:00:00-03");
		relogio.definir(LocalDateTime.of(2027, 1, 1, 6, 59, 0));
		volta();
		assertThat(quantos(2, "mensal")).isZero();

		relogio.definir(LocalDateTime.of(2027, 1, 1, 7, 0, 0));
		assertThat(volta().falhas()).isZero();
		assertThat(quantos(2, "mensal")).isEqualTo(1);
		assertThat(campo(2, "mensal", "desde") + " a " + campo(2, "mensal", "ate")).isEqualTo("2026-12-01 a 2026-12-31");
		assertThat(campo(2, "mensal", "emitido_por")).isEqualTo("sistema");
		volta();
		assertThat(quantos(2, "mensal")).as("a volta seguinte não duplica").isEqualTo(1);
	}

	@Test
	void car20_duas_voltas_ao_mesmo_tempo_emitem_o_mensal_uma_vez_so() throws Exception {
		aprovadoEm(2, "2026-10-15 10:00:00-03");
		relogio.definir(LocalDateTime.of(2027, 2, 1, 7, 0, 0));
		var largada = new CountDownLatch(1);
		var falhas = new AtomicInteger();
		var threads = new Thread[2];
		for (int i = 0; i < threads.length; i++) {
			threads[i] = new Thread(() -> {
				try {
					largada.await();
					falhas.addAndGet(marcos.volta().falhas());
				}
				catch (InterruptedException interrompida) {
					Thread.currentThread().interrupt();
				}
			});
			threads[i].start();
		}
		largada.countDown();
		for (Thread t : threads) {
			t.join();
		}
		assertThat(falhas.get()).isZero();
		assertThat(comoSuperusuario("SELECT count(*) FROM relatorio_emitido WHERE tenant_id = 2 AND tipo = 'mensal' AND desde = DATE '2027-01-01'"))
				.isEqualTo("1");
	}

	@Test
	void car21_o_recorte_do_teste_e_o_atraso() {
		// início em 10/11 com o fim do teste na assinatura em 09/12: o de dezembro cobre 10/12 a 31/12
		aprovadoEm(2, "2026-11-10 10:00:00-03");
		fimDoTesteNaAssinatura(2, "2026-12-09 23:00:00-03");
		// servidor parado em 01/01 e de volta em 03/01: emite o de dezembro, com o período de dezembro
		relogio.definir(LocalDateTime.of(2027, 1, 3, 10, 0, 0));
		volta();
		assertThat(campo(2, "mensal", "desde") + " a " + campo(2, "mensal", "ate")).isEqualTo("2026-12-10 a 2026-12-31");
	}

	@Test
	void car21_inicio_em_5_de_dezembro_nao_tem_mensal_de_dezembro() {
		aprovadoEm(2, "2026-12-05 10:00:00-03");
		relogio.definir(LocalDateTime.of(2027, 1, 1, 7, 0, 0));
		volta();
		assertThat(quantos(2, "mensal")).isZero();
	}

	@Test
	void car22_o_mensal_tem_os_numeros_da_previa_e_nunca_a_conta_em_reais() {
		String token = usuarioDoCliente(2, USUARIO_GESTAO_B, "gestao.b", gestao());
		aprovadoEm(2, "2026-10-15 10:00:00-03");
		conversaComResposta(2, 211, 201, "2026-12-10T20:00:00", 2, "oi");
		conversaComResposta(2, 212, 201, "2026-12-11T09:00:00", 4, "oi");
		relogio.definir(LocalDateTime.of(2027, 1, 1, 7, 0, 0));
		volta();
		// o relógio andou: o token vale uma hora a partir do instante em que é assinado
		token = tokenDoUsuario(USUARIO_GESTAO_B);

		var lista = corpo(obterFora("/api/cliente/relatorios", token));
		JsonNode mensal = null;
		for (JsonNode item : lista) {
			if ("mensal".equals(item.get("tipo").asString())) {
				mensal = corpo(obterFora("/api/cliente/relatorios/" + item.get("id").asLong(), token));
			}
		}
		assertThat(mensal).isNotNull();
		JsonNode previa = corpo(obterFora("/api/cliente/relatorios/previa?desde=2026-12-01&ate=2026-12-31", token));
		assertThat(mensal.get("conteudo").get("numeros")).isEqualTo(previa.get("conteudo").get("numeros"));
		JsonNode indicadores = corpo(obterFora("/api/atendimento/indicadores?desde=2026-12-01&ate=2026-12-31", token));
		assertThat(mensal.get("conteudo").get("numeros").get("atendidas").asLong()).isEqualTo(2)
				.isEqualTo(indicadores.get("volume").get("conversas_atendidas").asLong());
		assertThat(mensal.get("conteudo").has("conta_em_reais")).isFalse();
		assertThat(mensal.get("conteudo").get("abertura").isNull()).isTrue();
	}

	@Test
	void car23_a_lista_mostra_o_titulo_do_mes_e_a_recepcao_nao_ve_o_mensal() {
		String gestao = usuarioDoCliente(2, USUARIO_GESTAO_B, "gestao.b", gestao());
		String recepcao = usuarioDoCliente(2, USUARIO_RECEPCAO_B, "recepcao.b", recepcao());
		aprovadoEm(2, "2026-10-15 10:00:00-03");
		relogio.definir(LocalDateTime.of(2027, 1, 1, 7, 0, 0));
		volta();
		// o relógio andou: o token vale uma hora a partir do instante em que é assinado
		gestao = tokenDoUsuario(USUARIO_GESTAO_B);
		recepcao = tokenDoUsuario(USUARIO_RECEPCAO_B);
		var lista = corpo(obterFora("/api/cliente/relatorios", gestao));
		long idDoMensal = -1;
		for (JsonNode item : lista) {
			if ("mensal".equals(item.get("tipo").asString())) {
				assertThat(item.get("titulo").asString()).isEqualTo("Relatório de dezembro de 2026");
				idDoMensal = item.get("id").asLong();
			}
		}
		assertThat(idDoMensal).isPositive();
		assertThat(status(obterFora("/api/cliente/relatorios/" + idDoMensal, recepcao))).isEqualTo(403);
		assertThat(status(obterFora("/api/cliente/relatorios", recepcao))).isEqualTo(403);
	}

	@Test
	void car23_suspenso_e_sem_inicio_do_teste_nao_recebem_mensal() {
		criarCliente(3, "Clinica Suspensa", "suspenso");
		criarCliente(4, "Clinica Sem Inicio", "ativo");
		aprovadoEm(3, "2026-10-15 10:00:00-03");
		relogio.definir(LocalDateTime.of(2027, 1, 1, 7, 0, 0));
		volta();
		assertThat(quantos(3, "mensal")).as("suspenso").isZero();
		assertThat(quantos(4, "mensal")).as("sem início do teste").isZero();
		assertThat(quantos(1, "mensal")).as("o da instalação não tem início do teste").isZero();
	}
}
