package br.com.confirmia.assistente.base.equipe.provisionamento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.teste.BaseDoCadastro;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;

/**
 * Spec C, C2, D16, CAC.13 e CAC.14: os limites de taxa no banco (5 cadastros por IP por hora, 3 e-mails por endereço por hora, 20 por IP, 30 cadastros novos por dia). Estourou: {@code 429}
 * com {@code Retry-After} (ou {@code 503} no total do dia) <b>antes</b> de qualquer e-mail; duas instâncias sobre o mesmo banco somam; IP e e-mail só como HMAC; sem tentativa de graça.
 */
@ExtendWith(OutputCaptureExtension.class)
class LimitesDeTaxaTest extends BaseDoCadastro {

	@Autowired
	private JdbcClient jdbcDoContexto;
	@Autowired
	private TransactionTemplate transacao;
	@Autowired
	private HmacDeTaxa hmac;
	@Autowired
	private PropriedadesDeTaxa taxa;
	@Autowired
	private Clock relogioDoContexto;

	@Test
	void cac13_o_sexto_cadastro_do_mesmo_ip_na_hora_da_429_com_retry_after_e_nenhum_email() {
		for (int i = 0; i < 5; i++) {
			assertThat(status(cadastrarDeIp("pessoa" + i + "@clinica.com.br", "203.0.113.9"))).isEqualTo(202);
		}
		assertThat(carteiro.enviados()).hasSize(5);
		var sexto = cadastrarDeIp("pessoa6@clinica.com.br", "203.0.113.9");
		assertThat(status(sexto)).isEqualTo(429);
		assertThat(Long.parseLong(sexto.getResponse().getHeader("Retry-After"))).isBetween(1L, 3600L);
		assertThat(carteiro.enviados()).as("nenhum e-mail depois do limite").hasSize(5);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.cadastro")).isEqualTo(5L);
		// outro IP segue livre; uma hora depois o IP volta
		assertThat(status(cadastrarDeIp("outra@clinica.com.br", "203.0.113.10"))).isEqualTo(202);
		relogio.avancar(Duration.ofHours(1).plusMinutes(1));
		assertThat(status(cadastrarDeIp("pessoa7@clinica.com.br", "203.0.113.9"))).isEqualTo(202);
	}

	@Test
	void cac13_o_quarto_email_para_o_mesmo_endereco_na_hora_da_429() {
		for (int i = 0; i < 3; i++) {
			assertThat(status(cadastrarDeIp("mesma@clinica.com.br", "203.0.113." + (20 + i)))).isEqualTo(202);
		}
		var quarto = cadastrarDeIp("mesma@clinica.com.br", "203.0.113.30");
		assertThat(status(quarto)).isEqualTo(429);
		assertThat(carteiro.enviados()).hasSize(3);
		// "esqueci a senha" e "reenviar" dividem o mesmo limite por endereço
		assertThat(status(enviar("POST", "/api/conta/senha/esqueci", null, json("email", "mesma@clinica.com.br")))).isEqualTo(429);
		assertThat(status(enviar("POST", "/api/conta/verificar/reenviar", null, json("email", "mesma@clinica.com.br")))).isEqualTo(429);
	}

	@Test
	void cac13_acima_de_20_emails_por_ip_na_hora_da_429() {
		for (int i = 0; i < 20; i++) {
			assertThat(status(postDeIp("/api/conta/senha/esqueci", json("email", "x" + i + "@clinica.com.br"), "203.0.113.50"))).isEqualTo(202);
		}
		assertThat(status(postDeIp("/api/conta/senha/esqueci", json("email", "x21@clinica.com.br"), "203.0.113.50"))).isEqualTo(429);
	}

	@Test
	void cac13_o_total_diario_de_cadastros_novos_da_503_cadastro_indisponivel_e_um_warn(CapturedOutput saida) {
		for (int i = 0; i < 30; i++) {
			assertThat(status(cadastrarDeIp("pessoa" + i + "@clinica.com.br", "198.51.100." + (i + 1)))).as("cadastro " + i).isEqualTo(202);
		}
		var trinta_e_um = cadastrarDeIp("ultima@clinica.com.br", "198.51.100.200");
		assertThat(status(trinta_e_um)).isEqualTo(503);
		assertThat(detalhe(trinta_e_um)).isEqualTo("cadastro_indisponivel");
		assertThat(saida.getAll()).contains("Limite diário de cadastros novos (30) atingido");
		// D20: um aviso à equipe, com a chave de idempotência do dia; um segundo 503 no mesmo dia não manda outro
		assertThat(carteiro.enviados()).hasSize(31);
		var aviso = carteiro.ultimo();
		assertThat(aviso.para()).isEqualTo("equipe@exemplo.test");
		assertThat(aviso.chaveDeIdempotencia()).startsWith("limite-cadastros:").isEqualTo("limite-cadastros:" + java.time.LocalDate.now(relogio));
		assertThat(aviso.texto()).contains("30 cadastros novos");
		assertThat(status(cadastrarDeIp("outra@clinica.com.br", "198.51.100.201"))).isEqualTo(503);
		assertThat(carteiro.enviados()).hasSize(31);
		// o dia seguinte zera
		relogio.avancar(Duration.ofDays(1));
		assertThat(status(cadastrarDeIp("ultima@clinica.com.br", "198.51.100.200"))).isEqualTo(202);
	}

	@Test
	void o_total_do_dia_e_o_ultimo_a_ser_consumido_e_um_ip_so_nao_o_esgota() {
		for (int i = 0; i < 5; i++) {
			assertThat(status(cadastrarDeIp("pessoa" + i + "@clinica.com.br", "203.0.113.9"))).isEqualTo(202);
		}
		for (int i = 0; i < 10; i++) {
			assertThat(status(cadastrarDeIp("barrada" + i + "@clinica.com.br", "203.0.113.9"))).isEqualTo(429);
		}
		// o mesmo endereço além do limite por e-mail também não gasta o total do dia
		for (int i = 0; i < 4; i++) {
			cadastrarDeIp("mesma@clinica.com.br", "203.0.113." + (100 + i));
		}
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.tentativa WHERE tipo = 'cadastro_dia'"))
				.as("só os cadastros que passaram em todos os outros limites")
				.isEqualTo(8L);
	}

	@Test
	void cac13_o_ip_e_o_email_entram_na_tabela_so_como_hmac() {
		cadastrarDeIp("ana@clinica.com.br", "203.0.113.77");
		var chaves = linhasNaCamada("SELECT tipo, chave FROM equipe.tentativa");
		assertThat(chaves).isNotEmpty();
		for (var linha : chaves) {
			String chave = (String) linha.get("chave");
			assertThat(chave).doesNotContain("203.0.113.77").doesNotContain("ana@clinica");
			if (!"total".equals(chave)) {
				assertThat(chave).matches("[0-9a-f]{64}");
			}
		}
	}

	@Test
	void cac13_duas_instancias_sobre_o_mesmo_banco_somam_o_limite() throws Exception {
		var outraInstancia = new LimitesDeTaxa(jdbcDoContexto, transacao, relogioDoContexto, hmac, taxa);
		var limitesDestaInstancia = new LimitesDeTaxa(jdbcDoContexto, transacao, relogioDoContexto, hmac, taxa);
		var passaram = new AtomicInteger();
		var barrados = new AtomicInteger();
		var inicio = new CountDownLatch(1);
		try (var pool = Executors.newFixedThreadPool(12)) {
			var futuros = new ArrayList<java.util.concurrent.Future<?>>();
			for (int i = 0; i < 12; i++) {
				var instancia = i % 2 == 0 ? outraInstancia : limitesDestaInstancia;
				futuros.add(pool.submit(() -> {
					inicio.await();
					try {
						instancia.cadastroPorIp("203.0.113.88");
						passaram.incrementAndGet();
					}
					catch (ErroHttp barrado) {
						assertThat(barrado.status()).isEqualTo(429);
						barrados.incrementAndGet();
					}
					return null;
				}));
			}
			inicio.countDown();
			for (var f : futuros) {
				f.get();
			}
		}
		assertThat(passaram.get()).as("o limite de 5 por IP por hora vale para as duas instâncias juntas").isEqualTo(5);
		assertThat(barrados.get()).isEqualTo(7);
		assertThat(ForaDoContexto.chamar(() -> escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.tentativa WHERE tipo = 'cadastro_ip'"))).isEqualTo(5L);
	}

	@Test
	void cac14_o_pedido_com_isca_nao_conta_tentativa_alguma() {
		var r = enviar("POST", "/api/conta/cadastro", null, json("nome", "x", "email", "x@y.com", "site", "spam"));
		assertThat(status(r)).isEqualTo(202);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.tentativa")).isZero();
	}
}
