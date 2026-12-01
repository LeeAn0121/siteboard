import Search from "@mui/icons-material/Search";
import ExpandLess from "@mui/icons-material/ExpandLess";
import ExpandMore from "@mui/icons-material/ExpandMore";
import ChevronRight from "@mui/icons-material/ChevronRight";
import ArrowBack from "@mui/icons-material/ArrowBack";
import HomeOutlined from "@mui/icons-material/HomeOutlined";
import FolderOutlined from "@mui/icons-material/FolderOutlined";
import ArticleOutlined from "@mui/icons-material/ArticleOutlined";
import SettingsOutlined from "@mui/icons-material/SettingsOutlined";
import PhotoCameraOutlined from "@mui/icons-material/PhotoCameraOutlined";
import PhotoLibraryOutlined from "@mui/icons-material/PhotoLibraryOutlined";
import Check from "@mui/icons-material/Check";
import Close from "@mui/icons-material/Close";
import EditOutlined from "@mui/icons-material/EditOutlined";
import DeleteOutline from "@mui/icons-material/DeleteOutlined";
import ShareOutlined from "@mui/icons-material/ShareOutlined";
import MoreHoriz from "@mui/icons-material/MoreHoriz";

const icons = {
  search: Search, up: ExpandLess, down: ExpandMore, right: ChevronRight, back: ArrowBack,
  home: HomeOutlined, sites: FolderOutlined, records: ArticleOutlined, settings: SettingsOutlined,
  camera: PhotoCameraOutlined, gallery: PhotoLibraryOutlined,
  check: Check, close: Close, edit: EditOutlined, delete: DeleteOutline,
  share: ShareOutlined, more: MoreHoriz,
};

export function Icon({ name }: { name: keyof typeof icons }) {
  const MaterialIcon = icons[name];
  return <MaterialIcon aria-hidden="true" fontSize="small" />;
}
