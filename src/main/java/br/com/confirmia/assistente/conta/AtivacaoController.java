package br.com.confirmia.assistente.conta;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.provisionamento.FormularioDeAtivacao;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;

/**
 * O formulário de ativação do cliente (spec C, C3, D9): qualquer usuário do cliente vê o dele (o RLS não deixa ver o de outro); só o responsável de um cliente {@code pendente} salva o
 * rascunho a cada passo e o envia, uma vez, com o aceite dos quatro documentos (D8). Depois de enviado só a equipe muda. Rotas livres como as de aceite: o cliente pendente
 * só alcança as rotas de conta. Nada daqui leva dado de outro cliente.
 */
@RestController
@NoPerfilAtendimento
class AtivacaoController {

	private static final String ROTA = "/api/conta/ativacao";

	private final ContaDoCliente conta;
	private final FormularioDeAtivacao formulario;

	AtivacaoController(ContaDoCliente conta, FormularioDeAtivacao formulario) {
		this.conta = conta;
		this.formulario = formulario;
	}

	@GetMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	Map<String, Object> ler() {
		return saida(conta.ativacao());
	}

	@PutMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	@ComCorpoJson
	Map<String, Object> salvar(HttpServletRequest requisicao) {
		var erros = new Erros();
		var corpoJson = Pydantic.corpoJson(requisicao, erros);
		var respostas = corpoJson == null ? null : ModelosDaAtivacao.lerRascunho(corpoJson, erros, formulario);
		erros.lancarSeHouver();
		var sessao = (Sessao) requisicao.getAttribute(Sessao.ATRIBUTO);
		return saida(conta.salvarRascunho(sessao.usuarioId(), Objects.requireNonNull(respostas)));
	}

	@PostMapping(ROTA + "/enviar")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> enviar(HttpServletRequest requisicao) {
		var erros = new Erros();
		var corpoJson = Pydantic.corpoJson(requisicao, erros);
		var aceites = corpoJson == null ? null : ModelosDaAtivacao.lerEnvio(corpoJson, erros);
		erros.lancarSeHouver();
		var sessao = (Sessao) requisicao.getAttribute(Sessao.ATRIBUTO);
		var enviado = conta.enviar(sessao.usuarioId(), Objects.requireNonNull(aceites), requisicao.getRemoteAddr(), requisicao.getHeader("User-Agent"));
		return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(saida(enviado));
	}

	/** {@code estado}, {@code versao_do_formulario}, {@code enviado_em}, {@code atualizado_em}, {@code respostas} e os documentos que o envio aceita (versão vigente). */
	private static Map<String, Object> saida(ContaDoCliente.Ativacao ativacao) {
		var f = ativacao.formulario();
		var saida = new LinkedHashMap<String, Object>();
		saida.put("estado", f.estado().valor());
		saida.put("versao_do_formulario", f.versao());
		saida.put("enviado_em", f.enviadoEm());
		saida.put("atualizado_em", f.atualizadoEm());
		saida.put("respostas", f.respostas());
		List<Map<String, Object>> documentos = ativacao.aceitesDoEnvio().stream().map(a -> {
			var item = new LinkedHashMap<String, Object>();
			item.put("documento", a.documento());
			item.put("titulo", a.titulo());
			item.put("versao", a.versao());
			return (Map<String, Object>) item;
		}).toList();
		saida.put("aceites_do_envio", documentos);
		return saida;
	}
}
