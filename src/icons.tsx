import {
  IconCalendarEvent, IconMapPin, IconFileTypePdf, IconPlus, IconArrowUpRight, IconSun, IconDeviceMobile,
  IconAdjustmentsHorizontal, IconArrowLeft, IconBell, IconBuildingSkyscraper,
  IconCamera, IconCheck, IconChevronDown, IconChevronRight, IconChevronUp,
  IconClipboardText, IconCloud, IconCloudUpload, IconDots,
  IconFileSpreadsheet, IconForms, IconHome, IconInfoCircle, IconLayoutDashboard,
  IconMoonStars, IconPencil, IconPhotoEdit, IconPhotoPlus, IconPhotoScan,
  IconLibraryPhoto, IconSearch, IconSettings, IconShare, IconShieldCheck,
  IconTemplate, IconTrash, IconX,
} from "@tabler/icons-react";

const icons = {
  date: IconCalendarEvent, calendar: IconCalendarEvent, location: IconMapPin, pdf: IconFileTypePdf, add: IconPlus, open: IconArrowUpRight,
  light: IconSun, device: IconDeviceMobile, search: IconSearch, up: IconChevronUp, down: IconChevronDown, right: IconChevronRight,
  back: IconArrowLeft, home: IconHome, sites: IconBuildingSkyscraper, records: IconClipboardText,
  settings: IconSettings, camera: IconCamera, gallery: IconLibraryPhoto, check: IconCheck,
  close: IconX, edit: IconPencil, delete: IconTrash, share: IconShare, more: IconDots,
  fields: IconAdjustmentsHorizontal, templates: IconTemplate, watermark: IconPhotoEdit,
  recordForm: IconForms, manageRecords: IconLayoutDashboard, cloud: IconCloud,
  backup: IconCloudUpload, appearance: IconMoonStars, notifications: IconBell,
  privacy: IconShieldCheck, csv: IconFileSpreadsheet, info: IconInfoCircle,
  importPhoto: IconPhotoPlus, albumScan: IconPhotoScan,
};

export function Icon({ name }: { name: keyof typeof icons }) {
  const Glyph = icons[name];
  return <Glyph aria-hidden="true" size={21} stroke={1.85} />;
}
