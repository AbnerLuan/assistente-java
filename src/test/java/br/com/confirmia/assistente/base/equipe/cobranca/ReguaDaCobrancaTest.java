package br.com.confirmia.assistente.base.equipe.cobranca;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.email.Email;
import br.com.confirmia.assistente.base.teste.BaseDaCobranca;

/**
 * Spec A, CAA.4, CAA.6 e CAA.11: a régua suspende no 5º dia de atraso (a assinatura e o cliente na mesma transação), avisa a equipe, não repete, converge com duas réguas ao mesmo
 * tempo; a baixa manual reativa só o que a régua suspendeu; cliente sem assinatura (inclusive o da instalação) nunca é tocado. O webhook de mensagem de cliente suspenso (gravar sem
 * responder) é o da F4 (CAF4.22): aqui se prova que a régua deixa o cliente com a situação que ele lê.
 */
class ReguaDaCobrancaTest extends BaseDaCobranca {

	private List<String> assuntosParaEquipe() {
		return carteiro.enviados().stream().filter(e -> e.para().equals("equipe@exemplo.test")).map(Email::assunto).toList();
	}

	private long eventosDeEstado(long assinatura) {
		return escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.evento_da_assinatura WHERE assinatura_id = ? AND acao = 'estado' AND para = 'suspensa'",
				assinatura);
	}

	@Test
	void caa4_o_quinto_dia_suspende_a_assinatura_e_o_cliente_avisa_a_equipe_e_a_segunda_volta_nao_grava_nada() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-11-20");
		hoje(2026, 11, 24);
		assertThat(voltaDaRegua().mudancas()).isEqualTo(1);
		assertThat(estadoDaAssinatura(id)).isEqualTo("atrasada");
		assertThat(situacao(c.clienteId())).as("atrasada ainda é ativo").isEqualTo("ativo");
		hoje(2026, 11, 25);
		carteiro.zerar();
		assertThat(voltaDaRegua().mudancas()).isEqualTo(1);
		assertThat(estadoDaAssinatura(id)).isEqualTo("suspensa");
		assertThat(escalarNaCamada(String.class, "SELECT suspensa_por FROM equipe.assinatura WHERE id = ?", id)).isEqualTo("regua");
		assertThat(situacao(c.clienteId())).isEqualTo("suspenso");
		assertThat(escalarNaCamada(String.class, "SELECT public.situacao_do_cliente(?)", c.clienteId())).as("o que o webhook lê").isEqualTo("suspenso");
		assertThat(eventosDeEstado(id)).isEqualTo(1);
		assertThat(assuntosParaEquipe()).anyMatch(a -> a.contains("suspensa"));
		long eventos = escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.evento_da_assinatura WHERE assinatura_id = ?", id);
		carteiro.zerar();
		assertThat(voltaDaRegua().mudancas()).as("a segunda volta").isZero();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.evento_da_assinatura WHERE assinatura_id = ?", id)).isEqualTo(eventos);
		assertThat(carteiro.enviados()).isEmpty();
	}

	@Test
	void caa4_duas_reguas_ao_mesmo_tempo_geram_uma_transicao_so() throws Exception {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-11-20");
		hoje(2026, 11, 26);
		var largada = new CountDownLatch(1);
		var executor = Executors.newFixedThreadPool(2);
		try {
			List<Future<Integer>> voltas = List.of(executor.submit(() -> {
				largada.await();
				return voltaDaRegua().mudancas();
			}), executor.submit(() -> {
				largada.await();
				return voltaDaRegua().mudancas();
			}));
			largada.countDown();
			int total = voltas.get(0).get() + voltas.get(1).get();
			assertThat(total).as("só uma das duas viu a mudança").isEqualTo(1);
		}
		finally {
			executor.shutdownNow();
		}
		assertThat(estadoDaAssinatura(id)).isEqualTo("suspensa");
		assertThat(eventosDeEstado(id)).isEqualTo(1);
	}

	@Test
	void caa6_a_baixa_manual_reativa_o_que_a_regua_suspendeu() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-11-20");
		hoje(2026, 11, 26);
		voltaDaRegua();
		assertThat(situacao(c.clienteId())).isEqualTo("suspenso");
		var r = naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/pagamentos/manual",
				json("valor_centavos", MENSAL, "vencimento", "2026-11-20", "pago_em", "2026-11-26", "motivo", "Pix direto"));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("estado").asString()).isEqualTo("ativa");
		assertThat(estadoDaAssinatura(id)).isEqualTo("ativa");
		assertThat(situacao(c.clienteId())).isEqualTo("ativo");
		assertThat(linhasNaCamada("SELECT suspensa_por FROM equipe.assinatura WHERE id = ?", id).get(0).get("suspensa_por")).isNull();
	}

	@Test
	void caa6_a_baixa_nao_reativa_quem_a_equipe_suspendeu() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-11-20");
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/suspender", json("motivo", "abuso")))).isEqualTo(200);
		var r = naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/pagamentos/manual",
				json("valor_centavos", MENSAL, "vencimento", "2026-11-20", "pago_em", "2026-11-20", "motivo", "Pix direto"));
		assertThat(status(r)).isEqualTo(201);
		assertThat(estadoDaAssinatura(id)).isEqualTo("suspensa");
		assertThat(situacao(c.clienteId())).isEqualTo("suspenso");
	}

	@Test
	void caa6_em_assinatura_cancelada_a_baixa_e_gravada_o_estado_fica_e_a_equipe_e_avisada() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-11-20");
		hoje(2026, 12, 8);
		voltaDaRegua();
		assertThat(estadoDaAssinatura(id)).as("22 dias de atraso").isEqualTo("cancelada");
		assertThat(situacao(c.clienteId())).as("cancelada fica suspenso").isEqualTo("suspenso");
		carteiro.zerar();
		var r = naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/pagamentos/manual",
				json("valor_centavos", MENSAL, "vencimento", "2026-11-20", "pago_em", "2026-12-08", "motivo", "Pix direto"));
		assertThat(status(r)).isEqualTo(201);
		assertThat(corpo(r).get("estado").asString()).isEqualTo("cancelada");
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.pagamento WHERE assinatura_id = ?", id)).isEqualTo(1);
		assertThat(assuntosParaEquipe()).anyMatch(a -> a.contains("cancelada"));
	}

	@Test
	void caa11_cliente_sem_assinatura_inclusive_o_da_instalacao_nunca_e_tocado() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		hoje(2027, 6, 1);
		assertThat(voltaDaRegua().tratadas()).isZero();
		assertThat(situacao(c.clienteId())).isEqualTo("ativo");
		assertThat(situacao(1)).isEqualTo("ativo");
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.evento_da_assinatura")).isZero();
	}

	@Test
	void a_regua_nao_toca_cliente_pendente_nem_encerrado() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-11-20");
		noCliente(c.clienteId(), j -> j.sql("SELECT 1").query(Integer.class).single());
		br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado().semearComoDono(c.clienteId(),
				"UPDATE cliente SET situacao = 'encerrado' WHERE id = " + c.clienteId());
		hoje(2026, 12, 20);
		assertThat(voltaDaRegua().tratadas()).isZero();
		assertThat(estadoDaAssinatura(id)).isEqualTo("teste");
		br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado().semearComoDono(c.clienteId(),
				"UPDATE cliente SET situacao = 'ativo' WHERE id = " + c.clienteId());
	}

	@Test
	void o_aviso_de_fim_de_teste_sai_uma_vez_so_para_a_equipe_quando_nao_ha_cobranca_nem_cortesia() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-11-25");
		hoje(2026, 11, 21);
		voltaDaRegua();
		assertThat(assuntosParaEquipe()).as("faltam 4 dias").noneMatch(a -> a.contains("termina"));
		hoje(2026, 11, 22);
		voltaDaRegua();
		assertThat(assuntosParaEquipe()).filteredOn(a -> a.contains("termina")).hasSize(1);
		voltaDaRegua();
		hoje(2026, 11, 23);
		voltaDaRegua();
		assertThat(assuntosParaEquipe()).as("uma vez só").filteredOn(a -> a.contains("termina")).hasSize(1);
	}

	@Test
	void a_equipe_converte_a_suspensao_da_regua_em_suspensao_da_equipe_e_so_a_equipe_a_reativa() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-11-20");
		hoje(2026, 11, 26);
		voltaDaRegua();
		assertThat(escalarNaCamada(String.class, "SELECT suspensa_por FROM equipe.assinatura WHERE id = ?", id)).isEqualTo("regua");
		var r = naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/suspender", json("motivo", "abuso confirmado"));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(escalarNaCamada(String.class, "SELECT suspensa_por FROM equipe.assinatura WHERE id = ?", id)).isEqualTo("equipe");
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/pagamentos/manual",
				json("valor_centavos", MENSAL, "vencimento", "2026-11-20", "pago_em", "2026-11-26", "motivo", "Pix direto")))).isEqualTo(201);
		assertThat(estadoDaAssinatura(id)).as("a baixa não reativa o que a equipe suspendeu").isEqualTo("suspensa");
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/suspender", json("motivo", "de novo")))).as("já pela equipe")
				.isEqualTo(409);
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/reativar", json("motivo", "resolvido")))).isEqualTo(200);
		assertThat(estadoDaAssinatura(id)).isEqualTo("ativa");
	}
}
