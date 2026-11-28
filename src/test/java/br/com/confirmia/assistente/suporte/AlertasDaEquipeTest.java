package br.com.confirmia.assistente.suporte;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import br.com.confirmia.assistente.atendimento.LeituraDoResumo;
import br.com.confirmia.assistente.base.email.Email;

/**
 * Os alertas à equipe por e-mail ligados (spec Suporte, S4; CAS.16 e CAS.17): A com um número desconectado há 31 minutos, duas voltas no mesmo dia geram uma linha e um e-mail
 * (a chave de idempotência leva o cliente, o tipo e o dia); no dia seguinte, outro. O e-mail leva só o nome do cliente, o tipo e o link da ficha. Com o carteiro falhando, a volta
 * termina e a linha não é gravada. Nenhum caminho chama a Evolution.
 */
@TestPropertySource(properties = "assistente.suporte.alertas.ativo=true")
class AlertasDaEquipeTest extends BaseDosAlertas {

	private static final String TELEFONE = "5599888877775";
	private static final String JID = "5599888877776@s.whatsapp.net";
	private static final String TEXTO = "SENTINELA-TEXTO-DA-CONVERSA";

	@MockitoSpyBean
	private LeituraDoResumo leitura;

	private void desconectadoHa31Minutos() {
		semear(A,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, status_em, criado_em) VALUES (11, 'inst-11', 'Recepcao', '" + TELEFONE
						+ "', 'desconectado', '2026-10-15T13:59:00', now())",
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, criada_em) VALUES (21, 11, '" + JID
						+ "', 'Contato Sintetico', 'individual', now())",
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (21, '" + JID + "', 'user', '" + TEXTO
						+ "', '2026-10-15T13:00:00')");
	}

	private static String nomeDe(long cliente) {
		return comoSuperusuario("SELECT nome FROM cliente WHERE id = " + cliente);
	}

	private void semDadoDoClienteNoEmail(Email email) {
		String tudo = email.assunto() + "\n" + email.texto() + "\n" + email.html();
		assertThat(tudo).doesNotContain(TELEFONE, JID, TEXTO, "s.whatsapp.net", "US$", "$", "Contato Sintetico", "Recepcao");
	}

	@Test
	void cas16_duas_voltas_no_mesmo_dia_geram_uma_linha_e_um_email_e_no_dia_seguinte_outro() {
		desconectadoHa31Minutos();
		voltar();
		voltar();
		assertThat(linhasDeAlerta()).isEqualTo(1);
		assertThat(carteiro.enviados()).hasSize(1);
		Email email = carteiro.ultimo();
		assertThat(email.para()).isEqualTo("equipe@exemplo.test");
		assertThat(email.chaveDeIdempotencia()).isEqualTo("alerta:" + A + ":numero_desconectado:2026-10-15");
		assertThat(email.assunto()).contains(nomeDe(A));
		assertThat(email.texto()).contains(nomeDe(A), "desconectado", "/admin/equipe/clientes/" + A);
		semDadoDoClienteNoEmail(email);
		assertThat(alertas("tipo")).isEqualTo("numero_desconectado");

		relogio.definir(AGORA.plusDays(1));
		voltar();
		assertThat(linhasDeAlerta()).isEqualTo(2);
		assertThat(carteiro.enviados()).hasSize(2);
		assertThat(carteiro.ultimo().chaveDeIdempotencia()).isEqualTo("alerta:" + A + ":numero_desconectado:2026-10-16");
		assertThat(EVOLUTION.pedidos()).as("nenhum caminho da S4 chama a Evolution").isEmpty();
	}

	@Test
	void numero_desconectado_ha_menos_de_30_minutos_nao_avisa() {
		semear(A, "INSERT INTO numero (id, instancia, apelido, telefone, status, status_em, criado_em) VALUES (11, 'inst-11', 'Recepcao', '" + TELEFONE
				+ "', 'desconectado', '2026-10-15T14:10:00', now())");
		voltar();
		assertThat(carteiro.enviados()).isEmpty();
		assertThat(linhasDeAlerta()).isZero();
	}

	@Test
	void o_limite_de_custo_avisa_a_80_e_a_100_uma_vez_no_mes_sem_o_valor_em_dolar() {
		limiteDeCusto(A, "20");
		custoDeIa(A, "17", "2026-10-03T10:00:00");
		voltar();
		voltar();
		assertThat(carteiro.enviados()).hasSize(1);
		assertThat(carteiro.ultimo().chaveDeIdempotencia()).isEqualTo("alerta:" + A + ":limite_80:2026-10-01");
		assertThat(carteiro.ultimo().texto()).contains("80%").doesNotContain("17", "US$", "20");
		semDadoDoClienteNoEmail(carteiro.ultimo());
		relogio.definir(AGORA.plusDays(1));
		voltar();
		assertThat(carteiro.enviados()).as("no dia seguinte, o mesmo limite do mês não avisa de novo").hasSize(1);

		custoDeIa(A, "4", "2026-10-04T10:00:00");
		voltar();
		assertThat(carteiro.enviados()).hasSize(2);
		assertThat(carteiro.ultimo().chaveDeIdempotencia()).isEqualTo("alerta:" + A + ":limite_100:2026-10-01");
		assertThat(carteiro.ultimo().texto()).doesNotContain("21", "US$");
	}

	@Test
	void a_fotografia_que_falha_avisa_sem_a_mensagem_do_erro() {
		org.mockito.Mockito.doThrow(new IllegalStateException("SENTINELA-DA-MENSAGEM-DO-ERRO " + TELEFONE)).when(leitura).medir();
		voltar();
		assertThat(carteiro.enviados()).hasSize(2);
		assertThat(carteiro.enviados()).extracting(Email::chaveDeIdempotencia)
				.containsExactlyInAnyOrder("alerta:" + A + ":fotografia_falhou:2026-10-15", "alerta:" + B + ":fotografia_falhou:2026-10-15");
		for (Email email : carteiro.enviados()) {
			assertThat(email.texto() + email.html() + email.assunto()).doesNotContain("SENTINELA", TELEFONE);
		}
	}

	@Test
	void cas17_com_o_carteiro_falhando_a_volta_termina_a_linha_nao_e_gravada_e_a_volta_seguinte_tenta_de_novo() {
		desconectadoHa31Minutos();
		carteiro.falhar();
		var volta = voltar();
		assertThat(volta.fotografados()).as("a fotografia terminou").isEqualTo(2);
		assertThat(volta.falhas()).isZero();
		assertThat(linhasDeAlerta()).isZero();
		assertThat(carteiro.enviados()).isEmpty();

		carteiro.zerar();
		voltar();
		assertThat(linhasDeAlerta()).isEqualTo(1);
		assertThat(carteiro.enviados()).hasSize(1);
		assertThat(EVOLUTION.pedidos()).as("a Evolution falsa não recebeu nada").isEmpty();
	}

	@Test
	void com_o_carteiro_desligado_nada_sai_e_nenhuma_linha_e_gravada() {
		desconectadoHa31Minutos();
		carteiro.desligar();
		voltar();
		assertThat(linhasDeAlerta()).isZero();
	}
}
