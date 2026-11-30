package br.com.confirmia.assistente.sessao;

import java.util.Map;
import java.util.Set;

import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.sessao.infra.RepositorioDeUsuarios;
import jakarta.servlet.http.HttpServletRequest;

/**
 * {@code PUT /api/conta/nome} (spec P1, D6): o usuário logado troca o próprio nome em "Minha conta". Só o dele (a rota não tem id), aparado, de 1 a 100 caracteres (o limite do cadastro de
 * usuário). O e-mail/login não muda. Em "ver como" (a sessão de acesso da equipe, qualquer modo) a rota recusa {@code 403 somente_leitura}; quem não é usuário de um cliente (membro da
 * equipe fora de acesso) não tem nome de cliente para trocar.
 */
@RestController
@NoPerfilAtendimento
class NomeDaContaController {

	private static final Set<String> CAMPOS = Set.of("nome");

	private final RepositorioDeUsuarios usuarios;

	NomeDaContaController(RepositorioDeUsuarios usuarios) {
		this.usuarios = usuarios;
	}

	@PutMapping("/api/conta/nome")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	@ComCorpoJson
	Map<String, String> trocar(HttpServletRequest requisicao, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		if (sessao.equipe() != null && sessao.equipe().comAcesso()) {
			throw new ErroHttp(403, "somente_leitura");
		}
		Long id = sessao.usuarioId();
		if (id == null) {
			throw new ErroHttp(403, "usuario_do_cliente");
		}
		var erros = new Erros();
		var corpo = Pydantic.corpoJson(requisicao, erros);
		String nome = null;
		if (corpo != null) {
			var base = Pydantic.loc("body");
			var objeto = Pydantic.objeto(erros, base, corpo);
			if (objeto != null) {
				var no = objeto.get("nome");
				var loc = Pydantic.loc(base, "nome");
				if (no == null) {
					Pydantic.faltando(erros, loc);
				}
				else {
					nome = Pydantic.texto(erros, loc, no, true, 1, null, null);
					if (nome != null && nome.codePointCount(0, nome.length()) > ModelosDeSessao.LIMITE_NOME) {
						erros.adicionar(loc, "String should have at most " + ModelosDeSessao.LIMITE_NOME + " characters");
					}
				}
				Pydantic.extraProibido(erros, base, objeto, CAMPOS);
			}
		}
		erros.lancarSeHouver();
		String nomeValido = java.util.Objects.requireNonNull(nome);
		if (PythonTexto.temSurrogateSolto(nomeValido) || nomeValido.codePoints().anyMatch(Character::isISOControl)) {
			throw new ErroHttp(422, "texto com caractere inválido");
		}
		usuarios.atualizar(id, Map.of("nome", nomeValido), false, null);
		return Map.of("nome", nomeValido);
	}
}
