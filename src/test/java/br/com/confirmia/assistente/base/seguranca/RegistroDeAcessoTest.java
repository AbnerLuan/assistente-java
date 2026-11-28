package br.com.confirmia.assistente.base.seguranca;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;

import br.com.confirmia.assistente.base.teste.BaseDoCadastro;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.nucleo.ExpurgoDiario;

/**
 * Spec J, D4 (Marco Civil, art. 15): o registro de acesso ao painel, um por login bem-sucedido (IP e momento com fuso), e o expurgo de 6 meses (CAJ.17 a CAJ.21). Relógio fixo
 * em 12/10/2026 10:00 (fuso do relógio de teste), nada na rede, só endereços de documentação (RFC 5737).
 */
@ExtendWith(OutputCaptureExtension.class)
class RegistroDeAcessoTest extends BaseDoCadastro {

	private static final String SENHA_DO_DONO = "senha-admin-sintetica-dos-testes";

	@Autowired
	ExpurgoDiario expurgo;

	private long clienteDaAna() {
		cadastrar("ana@clinica.exemplo.test");
		assertThat(status(verificar(carteiro.tokenDoUltimo()))).isEqualTo(200);
		return escalarNaCamada(Long.class, "SELECT cliente_id FROM equipe.ativacao WHERE origem = 'autocadastro'");
	}

	private static long contar(String consulta) {
		return JdbcClient.create(PostgresDeTeste.compartilhado().comoSuperusuario()).sql(consulta).query(Long.class).single();
	}

	@Test
	void caj17_o_login_do_usuario_grava_usuario_login_ip_e_o_momento_com_fuso_e_o_recusado_nao_grava() {
		long cliente = clienteDaAna();

		var recusado = postDeIp("/api/auth/login", json("usuario", "ana@clinica.exemplo.test", "senha", "senha-errada-123456"), "198.51.100.8");
		assertThat(status(recusado)).isEqualTo(401);
		assertThat(contar("SELECT count(*) FROM registro_de_acesso WHERE ip = '198.51.100.8'")).as("login recusado não grava").isZero();

		var ok = postDeIp("/api/auth/login", json("usuario", "ana@clinica.exemplo.test", "senha", SENHA), "198.51.100.9");
		assertThat(status(ok)).as(texto(ok)).isEqualTo(200);

		var linhas = linhasNoCliente(cliente,
				"SELECT usuario_id, login, ip, extract(epoch FROM momento)::bigint AS epoch FROM registro_de_acesso WHERE ip = '198.51.100.9'");
		assertThat(linhas).hasSize(1);
		assertThat(linhas.getFirst()).containsEntry("login", "ana@clinica.exemplo.test").containsEntry("ip", "198.51.100.9").containsEntry("epoch",
				relogio.instant().getEpochSecond());
		assertThat((Long) linhas.getFirst().get("usuario_id")).isEqualTo(escalarNoCliente(cliente, Long.class, "SELECT id FROM painel_usuario"));
		// o momento tem fuso: timestamptz, não hora local solta
		assertThat(escalarNaCamada(String.class,
				"SELECT data_type FROM information_schema.columns WHERE table_name = 'registro_de_acesso' AND column_name = 'momento' AND table_schema = 'public'"))
				.isEqualTo("timestamp with time zone");
	}

	@Test
	void caj18_o_login_do_membro_da_equipe_grava_membro_ip_e_momento() {
		var ok = postDeIp("/api/auth/login", json("usuario", "dono", "senha", SENHA_DO_DONO), "198.51.100.20");
		assertThat(status(ok)).as(texto(ok)).isEqualTo(200);

		var linhas = linhasNaCamada("SELECT membro_id, ip, extract(epoch FROM momento)::bigint AS epoch FROM equipe.registro_de_acesso_do_membro");
		assertThat(linhas).hasSize(1);
		assertThat(linhas.getFirst()).containsEntry("membro_id", 1L).containsEntry("ip", "198.51.100.20").containsEntry("epoch",
				relogio.instant().getEpochSecond());
	}

	@Test
	void caj19_o_expurgo_apaga_so_o_que_passou_de_6_meses_de_calendario_nas_duas_tabelas_e_em_todos_os_clientes() {
		// o limite é 12/04/2026 10:00 (-03:00): 6 meses de calendário antes do relógio de teste
		PostgresDeTeste.compartilhado().semearComoDono(3, "INSERT INTO cliente (id, nome, situacao) VALUES (3, 'Suspensa Sintetica', 'suspenso')");
		PostgresDeTeste.compartilhado().semearComoDono(2, "INSERT INTO cliente (id, nome, situacao) VALUES (2, 'Ativa Sintetica', 'ativo')");
		for (long cliente : new long[]{1, 2, 3}) {
			String t = "INSERT INTO registro_de_acesso (tenant_id, usuario_id, login, ip, momento) VALUES (" + cliente
					+ ", 7, 'a@exemplo.test', '203.0.113.1', ";
			PostgresDeTeste.compartilhado().semearComoDono(cliente, t + "'2026-04-12T09:59:59-03:00')", t + "'2026-04-12T10:00:00-03:00')",
					t + "'2026-04-12T10:00:01-03:00')", t + "'2026-10-11T10:00:00-03:00')");
		}
		String e = "INSERT INTO equipe.registro_de_acesso_do_membro (membro_id, ip, momento) VALUES (1, '203.0.113.2', ";
		for (String instante : new String[]{"2026-04-12T09:59:59-03:00", "2026-04-12T10:00:00-03:00", "2026-10-11T10:00:00-03:00"}) {
			naCamada(j -> j.sql(e + "'" + instante + "')").update());
		}

		ForaDoContexto.executar(expurgo::ciclo);

		for (long cliente : new long[]{1, 2, 3}) {
			assertThat(contar("SELECT count(*) FROM registro_de_acesso WHERE tenant_id = " + cliente)).as("cliente " + cliente).isEqualTo(3);
			assertThat(contar("SELECT count(*) FROM registro_de_acesso WHERE tenant_id = " + cliente + " AND momento < '2026-04-12T10:00:00-03:00'")).isZero();
		}
		assertThat(contar("SELECT count(*) FROM equipe.registro_de_acesso_do_membro")).isEqualTo(2);
		assertThat(contar("SELECT count(*) FROM equipe.registro_de_acesso_do_membro WHERE momento < '2026-04-12T10:00:00-03:00'")).isZero();
	}

	@Test
	void caj20_um_cliente_nao_ve_o_registro_do_outro() {
		PostgresDeTeste.compartilhado().semearComoDono(2, "INSERT INTO cliente (id, nome, situacao) VALUES (2, 'Ativa Sintetica', 'ativo')");
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO registro_de_acesso (tenant_id, usuario_id, login, ip, momento) VALUES (2, 7, 'a@exemplo.test', '203.0.113.1', now())");
		assertThat(escalarNoCliente(2, Long.class, "SELECT count(*) FROM registro_de_acesso")).isEqualTo(1);
		assertThat(escalarNoCliente(1, Long.class, "SELECT count(*) FROM registro_de_acesso")).isZero();
	}

	@Test
	void caj21_se_a_gravacao_do_registro_falha_o_login_abre_a_sessao_e_o_log_nao_traz_o_ip(CapturedOutput saida) {
		clienteDaAna();
		PostgresDeTeste.gatilho("registro_de_acesso_falha", "BEFORE INSERT", "registro_de_acesso", null, "falha de teste");

		var ok = postDeIp("/api/auth/login", json("usuario", "ana@clinica.exemplo.test", "senha", SENHA), "198.51.100.77");

		assertThat(status(ok)).as(texto(ok)).isEqualTo(200);
		assertThat(corpo(ok).get("token").asString()).isNotBlank();
		assertThat(saida.getAll()).containsIgnoringCase("registro de acesso").doesNotContain("198.51.100.77");
	}

	@Test
	void j2_a_verificacao_do_cadastro_que_emite_a_sessao_tambem_grava_o_acesso() {
		cadastrar("ana@clinica.exemplo.test");
		var r = verificarDeIp(carteiro.tokenDoUltimo(), SENHA, "198.51.100.40");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		long cliente = escalarNaCamada(Long.class, "SELECT cliente_id FROM equipe.ativacao WHERE origem = 'autocadastro'");

		var linhas = linhasNoCliente(cliente, "SELECT login, ip, extract(epoch FROM momento)::bigint AS epoch FROM registro_de_acesso");

		assertThat(linhas).hasSize(1);
		assertThat(linhas.getFirst()).containsEntry("login", "ana@clinica.exemplo.test").containsEntry("ip", "198.51.100.40").containsEntry("epoch",
				relogio.instant().getEpochSecond());
	}

	@Test
	void j2_o_login_de_membro_pelo_login_grava_o_acesso_da_equipe() {
		var ok = postDeIp("/api/auth/login", json("usuario", "dono", "senha", SENHA_DO_DONO), "198.51.100.50");
		assertThat(status(ok)).as(texto(ok)).isEqualTo(200);

		var linhas = linhasNaCamada("SELECT membro_id, ip FROM equipe.registro_de_acesso_do_membro");

		assertThat(linhas).hasSize(1);
		assertThat(linhas.getFirst()).containsEntry("membro_id", 1L).containsEntry("ip", "198.51.100.50");
	}
}
