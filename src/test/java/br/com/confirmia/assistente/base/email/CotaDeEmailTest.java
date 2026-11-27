package br.com.confirmia.assistente.base.email;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.junit.jupiter.api.extension.ExtendWith;

import br.com.confirmia.assistente.base.email.CotaDeEmail.Classe;
import br.com.confirmia.assistente.base.erro.ErroHttp;

/**
 * Spec C, C2, D17, CAC.15a: a cota do plano (90 por dia, 2.900 por mês, reserva de 10 por dia para a operação), o aviso a 80% uma vez por período, a virada do dia e do mês pelo fuso do
 * relógio, e o Resend falso recebendo Authorization e Idempotency-Key.
 */
@ExtendWith(OutputCaptureExtension.class)
class CotaDeEmailTest {

	private static final ZoneId ZONA = ZoneId.of("America/Sao_Paulo");

	/** O contador em memória do teste (em produção é o banco). */
	private static final class ContadorEmMemoria implements ContadorDeEnvios {

		final List<Instant> envios = new ArrayList<>();
		final Set<String> avisos = new HashSet<>();
		Clock relogio;

		@Override
		public long enviadosDesde(Instant desde) {
			return envios.stream().filter(i -> !i.isBefore(desde)).count();
		}

		@Override
		public void registrarEnvio() {
			envios.add(relogio.instant());
		}

		@Override
		public boolean marcarAviso(String periodo) {
			return avisos.add(periodo);
		}
	}

	private static final class RelogioMutavel extends Clock {

		Instant agora;

		RelogioMutavel(Instant agora) {
			this.agora = agora;
		}

		@Override
		public ZoneId getZone() {
			return ZONA;
		}

		@Override
		public Clock withZone(ZoneId zona) {
			return this;
		}

		@Override
		public Instant instant() {
			return agora;
		}
	}

	private static Email email(int n) {
		return new Email("p" + n + "@exemplo.test", "a", "<p>a</p>", "a", "chave:" + n);
	}

	@Test
	void no_limite_do_dia_o_email_de_cadastro_da_503_sem_chamar_o_resend_e_a_operacao_usa_a_reserva() throws IOException {
		var relogio = new RelogioMutavel(Instant.parse("2026-11-27T15:00:00Z"));
		var contador = new ContadorEmMemoria();
		contador.relogio = relogio;
		try (var falso = new ResendFalso()) {
			var envio = new EnvioDeEmail(new CarteiroResend(falso.url(), "re_chave-sintetica-0002", "x <nao-responda@exemplo.test>", "", Duration.ofSeconds(2)),
					new CotaDeEmail(contador, relogio, 90, 2900, 10, 100), "", false);
			for (int i = 0; i < 90; i++) {
				envio.enviar(email(i), Classe.CADASTRO);
			}
			assertThat(falso.pedidos()).hasSize(90);
			assertThatThrownBy(() -> envio.enviar(email(1000), Classe.CADASTRO)).isInstanceOfSatisfying(ErroHttp.class,
					e -> assertThat(e.status()).isEqualTo(503));
			assertThat(falso.pedidos()).as("nenhuma chamada ao provedor depois do limite").hasSize(90);
			// a reserva de 10 por dia: aviso à equipe e "conta ativada"
			for (int i = 0; i < 10; i++) {
				envio.enviar(email(2000 + i), Classe.OPERACAO);
			}
			assertThat(falso.pedidos()).hasSize(100);
			assertThatThrownBy(() -> envio.enviar(email(3000), Classe.OPERACAO)).isInstanceOf(ErroHttp.class);
			// cada pedido leva Authorization e Idempotency-Key
			assertThat(falso.pedidos()).allSatisfy(p -> {
				assertThat(p.autorizacao()).isEqualTo("Bearer re_chave-sintetica-0002");
				assertThat(p.chave()).startsWith("chave:");
			});
			// o dia seguinte zera o diário
			relogio.agora = relogio.agora.plus(Duration.ofDays(1));
			envio.enviar(email(4000), Classe.CADASTRO);
			assertThat(falso.pedidos()).hasSize(101);
		}
	}

	@Test
	void no_limite_do_mes_o_cadastro_para_mesmo_com_o_dia_livre() {
		var relogio = new RelogioMutavel(Instant.parse("2026-11-10T15:00:00Z"));
		var contador = new ContadorEmMemoria();
		contador.relogio = relogio;
		// 2.900 envios espalhados nos dias anteriores do mês
		for (int i = 0; i < 2900; i++) {
			contador.envios.add(Instant.parse("2026-11-02T15:00:00Z"));
		}
		var cota = new CotaDeEmail(contador, relogio, 90, 2900, 10, 100);
		assertThat(cota.cabe(Classe.CADASTRO)).isFalse();
		assertThat(cota.cabe(Classe.OPERACAO)).as("a reserva mensal de 100").isTrue();
		// o mês seguinte zera o mensal
		relogio.agora = Instant.parse("2026-12-01T15:00:00Z");
		assertThat(cota.cabe(Classe.CADASTRO)).isTrue();
	}

	@Test
	void a_80_por_cento_sai_um_warn_e_o_aviso_a_equipe_uma_vez_por_periodo(CapturedOutput saida) throws IOException {
		var relogio = new RelogioMutavel(Instant.parse("2026-11-27T15:00:00Z"));
		var contador = new ContadorEmMemoria();
		contador.relogio = relogio;
		try (var falso = new ResendFalso()) {
			var envio = new EnvioDeEmail(new CarteiroResend(falso.url(), "re_chave-sintetica-0003", "x <nao-responda@exemplo.test>", "", Duration.ofSeconds(2)),
					new CotaDeEmail(contador, relogio, 90, 2900, 10, 100), "equipe@exemplo.test", false);
			for (int i = 0; i < 80; i++) {
				envio.enviar(email(i), Classe.CADASTRO);
			}
			assertThat(saida.getAll()).contains("Cota diária de e-mail a 72 de 90").doesNotContain("equipe@exemplo.test");
			long paraAEquipe = falso.pedidos().stream().filter(p -> p.corpo().contains("equipe@exemplo.test")).count();
			assertThat(paraAEquipe).isEqualTo(1);
			assertThat(contador.avisos).containsExactly("dia:2026-11-27");
			// 80 de cadastro + 1 aviso; mais envios no mesmo dia não repetem o aviso
			assertThat(falso.pedidos()).hasSize(81);
			assertThat(contador.envios).hasSize(81);
		}
	}

	@Test
	void o_dia_vira_pelo_fuso_do_relogio_e_nao_por_utc() {
		// 02:30 UTC de 28/11 ainda é 27/11 em São Paulo (23:30): o mesmo dia
		var relogio = new RelogioMutavel(Instant.parse("2026-11-28T02:30:00Z"));
		var contador = new ContadorEmMemoria();
		contador.relogio = relogio;
		for (int i = 0; i < 90; i++) {
			contador.envios.add(Instant.parse("2026-11-27T13:00:00Z"));
		}
		var cota = new CotaDeEmail(contador, relogio, 90, 2900, 10, 100);
		assertThat(cota.cabe(Classe.CADASTRO)).isFalse();
		relogio.agora = Instant.parse("2026-11-28T03:30:00Z");
		assertThat(cota.cabe(Classe.CADASTRO)).as("meia-noite em São Paulo").isTrue();
		assertThat(ZoneOffset.UTC).isNotNull();
	}
}
