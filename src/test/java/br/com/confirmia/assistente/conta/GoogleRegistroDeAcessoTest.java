package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.BaseDoGoogle;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec J, D4, e spec C, C4: a entrada com Google abre uma sessão e é um acesso como o login e a verificação do e-mail. A troca do código grava o registro de acesso (Marco Civil,
 * art. 15) do usuário, com o login dele e o IP de quem trocou, no cliente dele, e só quando a sessão é de fato aberta.
 */
class GoogleRegistroDeAcessoTest extends BaseDoGoogle {

	private static final String IP = "198.51.100.7";

	private long registros(long clienteId) {
		return escalarNoCliente(clienteId, Long.class, "SELECT count(*) FROM registro_de_acesso");
	}

	@Test
	void a_troca_do_usuario_ja_ligado_ao_google_grava_o_acesso_com_login_ip_e_momento() {
		var conta = contaPorEmail("ana@clinica.com.br");
		ligarGoogle(conta, "sub-da-ana");
		long antes = registros(conta.clienteId());

		var troca = trocarDeIp(codigoDeTroca(entrarComGoogle("sub-da-ana", "ana@clinica.com.br")), IP);

		assertThat(status(troca)).as(texto(troca)).isEqualTo(200);
		assertThat(registros(conta.clienteId())).isEqualTo(antes + 1);
		var linha = linhasNoCliente(conta.clienteId(), "SELECT usuario_id, login, ip, momento IS NOT NULL AS com_momento FROM registro_de_acesso WHERE ip = ?",
				IP)
				.getFirst();
		assertThat(linha).containsEntry("usuario_id", conta.usuarioId()).containsEntry("login", "ana@clinica.com.br").containsEntry("ip", IP)
				.containsEntry("com_momento", true);
	}

	@Test
	void ligar_o_google_pelo_email_verificado_tambem_e_um_acesso() {
		var conta = contaPorEmail("bia@gmail.com");
		long antes = registros(conta.clienteId());

		var troca = trocarDeIp(codigoDeTroca(entrarComGoogle("sub-da-bia", "bia@gmail.com")), IP);

		assertThat(status(troca)).as(texto(troca)).isEqualTo(200);
		assertThat(identidadesDoGoogle(conta)).isEqualTo(1L);
		assertThat(registros(conta.clienteId())).isEqualTo(antes + 1);
	}

	@Test
	void o_usuario_novo_do_google_tem_o_primeiro_acesso_registrado_no_cliente_que_nasceu() {
		String codigo = codigoDeTroca(entrarComGoogle("sub-nova", "nova@clinica.com.br"));
		assertThat(status(trocarDeIp(codigo, IP))).isEqualTo(409);

		var criado = trocar(codigo, aceitesDoCadastro());

		assertThat(status(criado)).as(texto(criado)).isEqualTo(200);
		long clienteId = escalarNaCamada(Long.class, "SELECT cliente_id FROM equipe.ativacao WHERE origem = 'autocadastro'");
		var linhas = linhasNoCliente(clienteId, "SELECT login, ip FROM registro_de_acesso");
		assertThat(linhas).hasSize(1);
		assertThat(linhas.getFirst()).containsEntry("login", "nova@clinica.com.br");
	}

	@Test
	void cau5_21d_a_entrada_com_google_grava_o_ultimo_login_no_momento_do_relogio_e_a_recusada_nao() {
		var conta = contaPorEmail("duda@clinica.com.br");
		ligarGoogle(conta, "sub-da-duda");
		// a conta de teste nasce pela verificação do e-mail, que já grava a entrada: zera para provar só a do Google
		PostgresDeTeste.compartilhado().semearComoDono(conta.clienteId(), "UPDATE painel_usuario SET ultimo_login_em = NULL WHERE id = " + conta.usuarioId());
		assertThat(escalarNoCliente(conta.clienteId(), Boolean.class, "SELECT ultimo_login_em IS NULL FROM painel_usuario WHERE id = ?", conta.usuarioId()))
				.isTrue();
		long esperado = relogio.instant().getEpochSecond();

		// código inválido: nada de sessão, nada de entrada
		assertThat(status(trocarDeIp("A".repeat(43), IP))).isEqualTo(410);
		assertThat(escalarNoCliente(conta.clienteId(), Boolean.class, "SELECT ultimo_login_em IS NULL FROM painel_usuario WHERE id = ?", conta.usuarioId()))
				.isTrue();

		assertThat(status(trocarDeIp(codigoDeTroca(entrarComGoogle("sub-da-duda", "duda@clinica.com.br")), IP))).isEqualTo(200);
		assertThat(escalarNoCliente(conta.clienteId(), Long.class, "SELECT extract(epoch FROM ultimo_login_em)::bigint FROM painel_usuario WHERE id = ?",
				conta.usuarioId())).isEqualTo(esperado);
	}

	@Test
	void cau5_21d_falha_ao_gravar_o_ultimo_login_nao_cancela_a_sessao() {
		var conta = contaPorEmail("edu@clinica.com.br");
		ligarGoogle(conta, "sub-do-edu");
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(conta.clienteId(), "UPDATE painel_usuario SET ultimo_login_em = NULL WHERE id = " + conta.usuarioId());
		// simula a falha da gravação: a coluna recusa qualquer data
		banco.semearComoDono(conta.clienteId(), "ALTER TABLE painel_usuario ADD CONSTRAINT sem_login_no_teste CHECK (ultimo_login_em IS NULL)");
		try {
			var troca = trocarDeIp(codigoDeTroca(entrarComGoogle("sub-do-edu", "edu@clinica.com.br")), IP);
			assertThat(status(troca)).as(texto(troca)).isEqualTo(200);
			assertThat(corpo(troca).get("token").asString()).isNotBlank();
		}
		finally {
			banco.semearComoDono(conta.clienteId(), "ALTER TABLE painel_usuario DROP CONSTRAINT sem_login_no_teste");
		}
		assertThat(escalarNoCliente(conta.clienteId(), Boolean.class, "SELECT ultimo_login_em IS NULL FROM painel_usuario WHERE id = ?", conta.usuarioId()))
				.isTrue();
	}

	@Test
	void cau5_21d_o_usuario_novo_do_google_ja_nasce_com_o_ultimo_login() {
		String codigo = codigoDeTroca(entrarComGoogle("sub-nova2", "nova2@clinica.com.br"));
		assertThat(status(trocar(codigo, aceitesDoCadastro()))).isEqualTo(200);
		long clienteId = escalarNaCamada(Long.class, "SELECT cliente_id FROM equipe.ativacao WHERE origem = 'autocadastro'");
		assertThat(escalarNoCliente(clienteId, Boolean.class, "SELECT ultimo_login_em IS NOT NULL FROM painel_usuario")).isTrue();
	}

	@Test
	void troca_recusada_nao_grava_acesso() {
		var conta = contaPorEmail("cris@clinica.com.br");
		ligarGoogle(conta, "sub-da-cris");
		String codigo = codigoDeTroca(entrarComGoogle("sub-da-cris", "cris@clinica.com.br"));
		assertThat(status(trocarDeIp(codigo, IP))).isEqualTo(200);
		long depoisDaPrimeira = registros(conta.clienteId());

		// o mesmo código de novo: 410, sem sessão e sem registro
		assertThat(status(trocarDeIp(codigo, IP))).isEqualTo(410);
		// usuário inativo: 401, sem sessão e sem registro
		PostgresDeTeste.compartilhado().semearComoDono(conta.clienteId(), "UPDATE painel_usuario SET ativo = false WHERE id = " + conta.usuarioId());
		assertThat(status(trocarDeIp(codigoDeTroca(entrarComGoogle("sub-da-cris", "cris@clinica.com.br")), IP))).isEqualTo(401);

		assertThat(registros(conta.clienteId())).isEqualTo(depoisDaPrimeira);
	}
}
