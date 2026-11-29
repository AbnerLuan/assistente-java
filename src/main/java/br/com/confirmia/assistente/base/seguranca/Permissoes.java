package br.com.confirmia.assistente.base.seguranca;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ClienteDaInstalacao;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.equipe.FuncoesLiberadas;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes.Rota;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.config.Perfil;

/**
 * Permissões dos usuários por função (permissoes.py + conferir_permissao): lidas do banco a cada pedido. Só vale linha
 * de função do perfil e com nível que a função tem; o dono pode tudo.
 */
@Component
public class Permissoes {

	private final JdbcClient jdbc;
	private final Perfil perfil;
	private final ClienteDaInstalacao instalacao;
	private final FuncoesLiberadas liberadas;

	Permissoes(JdbcClient jdbc, Perfil perfil, ClienteDaInstalacao instalacao, FuncoesLiberadas liberadas) {
		this.jdbc = jdbc;
		this.perfil = perfil;
		this.instalacao = instalacao;
		this.liberadas = liberadas;
	}

	/**
	 * A conferência do Python, na mesma ordem: o dono passa; com trocar_senha só as de DURANTE_TROCA_DE_SENHA; livres
	 * para qualquer sessão; só do dono e função/nível contra a permissão efetiva; e, no ATENDIMENTO, as que só o dono
	 * alcança mesmo com a função. O 403 leva a função (ou "master", ou "trocar_senha") no detalhe.
	 */
	public void conferir(Sessao sessao, String metodo, String rota, String funcao, String nivelExigido) {
		if (CatalogoDePermissoes.EQUIPE.equals(funcao)) {
			// As rotas da equipe (F4b, D12): só o membro, na instalação dele; o usuário do painel e a sessão de acesso recebem o 403 de rota do dono
			if (sessao.equipe() == null || sessao.equipe().comAcesso()) {
				throw new ErroHttp(403, CatalogoDePermissoes.MASTER);
			}
			return;
		}
		if (sessao.dono()) {
			return;
		}
		if (sessao.trocarSenha() && !CatalogoDePermissoes.DURANTE_TROCA_DE_SENHA.contains(new Rota(metodo, rota))) {
			throw new ErroHttp(403, "trocar_senha");
		}
		if (CatalogoDePermissoes.LIVRE.equals(funcao)) {
			return;
		}
		// O log do servidor mistura clientes (D11): só a sessão do cliente da instalação o lê; para os outros, o 403 de quem não tem a função
		if (CatalogoDePermissoes.FUNCAO_LOGS.equals(funcao) && !daInstalacao()) {
			throw new ErroHttp(403, funcao);
		}
		if (CatalogoDePermissoes.MASTER.equals(funcao)
				|| !basta(efetivas(sessao.usuarioId()).get(funcao), nivelExigido)) {
			throw new ErroHttp(403, funcao);
		}
		// Spec P, D8: apagar, ligar/desligar, desconectar e ressincronizar o número é da equipe, para o cliente que não é o da instalação
		if (CatalogoDePermissoes.SO_EQUIPE_FORA_DA_INSTALACAO.contains(new Rota(metodo, rota)) && !daInstalacao()) {
			throw new ErroHttp(403, CatalogoDePermissoes.MASTER);
		}
		if (perfil.atendimento() && CatalogoDePermissoes.SO_MASTER_NO_ATENDIMENTO.contains(new Rota(metodo, rota))) {
			throw new ErroHttp(403, CatalogoDePermissoes.MASTER);
		}
	}

	/** A sessão é do cliente da instalação (a operação)? Sem cliente no contexto, não. */
	public boolean daInstalacao() {
		return ContextoDoCliente.atual().filter(instalacao.id()::equals).isPresent();
	}

	/**
	 * A pessoa pode ler o texto das mensagens (spec P, D17.1)? O cliente da instalação, como sempre; nos outros clientes, só quem tem {@code atendimento_conversas}
	 * (ver): é onde há dado de saúde, e a fila e os sem resposta não podem mostrar a prévia a quem não vê a conversa.
	 */
	public boolean veTextoDasMensagens(Sessao sessao) {
		if (!perfil.atendimento() || daInstalacao()) {
			return true;
		}
		Map<String, String> funcoes = sessao.dono() ? doMaster() : efetivas(sessao.usuarioId());
		return basta(funcoes.get("atendimento_conversas"), "ver");
	}

	/** As permissões do usuário que valem neste perfil, na ordem da função (como o ORDER BY do Python). */
	public Map<String, String> efetivas(long usuarioId) {
		Set<String> doPerfil = Set.copyOf(CatalogoDePermissoes.funcoesDoPerfil(perfil.nome()));
		// Spec P, D5: no ATENDIMENTO, fora da instalação as funções técnicas nunca valem, mesmo gravadas; o 403 de quem não tem a função sai do conferir
		boolean semTecnicas = perfil.atendimento() && !daInstalacao();
		// Spec O, O5: a função técnica que a equipe liberou para este cliente deixa de ser barrada (Acessos do cliente)
		Set<String> destravadas = semTecnicas ? liberadas.permissoesLiberadas() : Set.of();
		var efetivas = new LinkedHashMap<String, String>();
		jdbc.sql("SELECT funcao, nivel FROM painel_permissao WHERE usuario_id = ? ORDER BY funcao")
				.param(usuarioId)
				.query((rs, n) -> new String[]{rs.getString("funcao"), rs.getString("nivel")})
				.list()
				.forEach(linha -> {
					if (doPerfil.contains(linha[0]) && !(semTecnicas && FuncoesDoCliente.tecnica(linha[0]) && !destravadas.contains(linha[0]))
							&& CatalogoDePermissoes.FUNCOES.get(linha[0]).niveis().contains(linha[1])) {
						efetivas.put(linha[0], linha[1]);
					}
				});
		// O responsável do cliente recebe a função liberada no nível mais alto (sem ela ninguém a teria: o painel não concede função técnica); os demais só a têm se a grade deles a trouxer
		if (ehResponsavel(efetivas)) {
			for (String funcao : destravadas) {
				if (doPerfil.contains(funcao)) {
					efetivas.putIfAbsent(funcao, CatalogoDePermissoes.nivelMaximo(funcao));
				}
			}
		}
		return efetivas;
	}

	/** A função cujo nível "editar" faz de alguém o responsável do cliente (spec P, D17.5, até a conta trazer outro critério). */
	public static final String FUNCAO_DO_RESPONSAVEL = "atendimento_exclusao";

	/** Estas funções efetivas fazem da pessoa o responsável do cliente? A mesma regra do painel ({@code PainelDoCliente}) e dos avisos jurídicos (spec J). */
	public static boolean ehResponsavel(Map<String, String> funcoes) {
		return "editar".equals(funcoes.get(FUNCAO_DO_RESPONSAVEL));
	}

	/** O responsável do cliente do contexto: o usuário <b>ativo</b> de menor id cujas permissões efetivas o fazem responsável ({@link #ehResponsavel}); vazio se não há. */
	public java.util.Optional<Long> usuarioResponsavel() {
		for (Long id : jdbc.sql("SELECT id FROM painel_usuario WHERE ativo ORDER BY id").query(Long.class).list()) {
			if (ehResponsavel(efetivas(id))) {
				return java.util.Optional.of(id);
			}
		}
		return java.util.Optional.empty();
	}

	/** O dono tem o nível mais alto de toda função do perfil. */
	public Map<String, String> doMaster() {
		return CatalogoDePermissoes.funcoesDoPerfil(perfil.nome())
				.stream()
				.collect(Collectors.toMap(f -> f, CatalogoDePermissoes::nivelMaximo, (a, b) -> a, LinkedHashMap::new));
	}

	/** A função técnica não vale para o cliente de que o pedido é (spec P, D5): quem grava permissão para ele recusa com 422. */
	public boolean tecnicaForaDaInstalacao(String funcao) {
		return perfil.atendimento() && FuncoesDoCliente.tecnica(funcao) && !daInstalacao() && !liberadas.permissoesLiberadas().contains(funcao);
	}

	public java.util.List<Map<String, Object>> catalogoDoPerfil() {
		return CatalogoDePermissoes.catalogoDoPerfil(perfil.nome());
	}

	public java.util.List<String> funcoesDoPerfil() {
		return CatalogoDePermissoes.funcoesDoPerfil(perfil.nome());
	}

	static boolean basta(@org.jspecify.annotations.Nullable String nivelDoUsuario, String nivelExigido) {
		if (nivelDoUsuario == null || !CatalogoDePermissoes.NIVEIS.contains(nivelDoUsuario)) {
			return false;
		}
		return CatalogoDePermissoes.NIVEIS.indexOf(nivelDoUsuario) >= CatalogoDePermissoes.NIVEIS.indexOf(nivelExigido);
	}
}
